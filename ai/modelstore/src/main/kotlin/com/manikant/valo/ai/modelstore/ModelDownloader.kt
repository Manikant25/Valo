package com.manikant.valo.ai.modelstore

import com.manikant.valo.ai.llm.InMemoryVerifiedModelStore
import com.manikant.valo.ai.llm.ModelFileVerifier
import com.manikant.valo.ai.llm.ModelIntegrityException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection

/** Why a download stopped. */
sealed interface DownloadFailure {
    /** Worth trying again later: the partial file is kept, and the next try resumes it. */
    val retryable: Boolean

    /** The phone has less free space than the rest of the file plus a margin. */
    data class NotEnoughSpace(val neededBytes: Long) : DownloadFailure {
        override val retryable get() = false
    }

    /** The connection failed or ended early. */
    data class Network(val detail: String) : DownloadFailure {
        override val retryable get() = true
    }

    /** The server answered with something other than the file asked for. */
    data class Server(val status: Int) : DownloadFailure {
        override val retryable get() = true
    }

    /** The whole file arrived but isn't the catalogue's (size or SHA-256): it was deleted. */
    data object Corrupt : DownloadFailure {
        override val retryable get() = false
    }

    /** A request or redirect would have gone to a host outside [ModelHosts]. */
    data class BlockedHost(val host: String) : DownloadFailure {
        override val retryable get() = false
    }
}

/** How a [ModelDownloader.download] ended. */
sealed interface DownloadResult {
    /** The verified file, in place. */
    data class Done(val file: File) : DownloadResult

    data class Failed(val failure: DownloadFailure) : DownloadResult
}

/** Where a download is, for the progress notification and [ModelState]. */
sealed interface DownloadProgress {
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : DownloadProgress

    /** All bytes are in; hashing them. */
    data object Verifying : DownloadProgress
}

/**
 * Downloads a [CatalogModel] into [modelsDir] (`filesDir/models/` in the app):
 *
 * 1. The bytes go to `<file>.tmp`. A `.tmp` left by an earlier try is resumed with an HTTP `Range`
 *    request; if the server's `Content-Range` doesn't continue exactly where the file ends, or it
 *    sends the whole file instead (200), the download starts over.
 * 2. Before any request the free space is checked against the bytes still to come plus
 *    [FREE_SPACE_MARGIN_BYTES].
 * 3. When all bytes are in, the `.tmp` is checked against the catalogue's size and SHA-256. A
 *    mismatch deletes it ([DownloadFailure.Corrupt]); a match renames it to the model's file name,
 *    so the runtime only ever sees a verified file.
 *
 * Cancelling (the coroutine) stops between chunks and keeps the `.tmp` for the next try.
 */
class ModelDownloader(
    private val source: ModelSource,
    private val modelsDir: File,
    private val freeSpace: (File) -> Long = File::getUsableSpace,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    fun finalFile(model: CatalogModel) = File(modelsDir, model.fileName)

    fun partialFile(model: CatalogModel) = File(modelsDir, model.fileName + PARTIAL_SUFFIX)

    suspend fun download(model: CatalogModel, onProgress: suspend (DownloadProgress) -> Unit = {}): DownloadResult =
        withContext(ioDispatcher) {
            val target = finalFile(model)
            val size = model.integrity.sizeBytes
            // Only a verified file is ever renamed into place.
            if (target.isFile && target.length() == size) return@withContext DownloadResult.Done(target)
            if (!modelsDir.isDirectory && !modelsDir.mkdirs()) {
                return@withContext DownloadResult.Failed(DownloadFailure.Network("Can't create ${modelsDir.name}"))
            }
            val partial = partialFile(model)
            if (partial.length() > size) partial.delete()

            val needed = size - partial.length() + FREE_SPACE_MARGIN_BYTES
            if (freeSpace(modelsDir) < needed) {
                return@withContext DownloadResult.Failed(DownloadFailure.NotEnoughSpace(needed))
            }

            val fetched = try {
                fetch(model, partial, onProgress)
            } catch (e: BlockedHostException) {
                DownloadFailure.BlockedHost(e.host)
            } catch (e: IOException) {
                DownloadFailure.Network(e::class.simpleName.orEmpty())
            }
            if (fetched != null) return@withContext DownloadResult.Failed(fetched)

            onProgress(DownloadProgress.Verifying)
            try {
                ModelFileVerifier(InMemoryVerifiedModelStore(), ioDispatcher).verify(partial, model.integrity)
            } catch (_: ModelIntegrityException) {
                partial.delete()
                return@withContext DownloadResult.Failed(DownloadFailure.Corrupt)
            }
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) {
                return@withContext DownloadResult.Failed(DownloadFailure.Network("Can't move ${partial.name}"))
            }
            DownloadResult.Done(target)
        }

    /**
     * Brings [partial] to the full size. Returns null when it has every byte, or why not. A
     * response that doesn't continue the file restarts it once from byte 0.
     */
    private suspend fun fetch(
        model: CatalogModel,
        partial: File,
        onProgress: suspend (DownloadProgress) -> Unit,
    ): DownloadFailure? {
        val size = model.integrity.sizeBytes
        var restarted = false
        var failure: DownloadFailure? = null
        var finished = false
        while (!finished && partial.length() < size) {
            val from = partial.length()
            val step = source.open(model.url, from).use { response ->
                when (val plan = plan(response, from, size)) {
                    is Plan.Write -> write(response, partial, plan.append, size, onProgress)
                    is Plan.Restart, is Plan.Fail -> plan
                }
            }
            when {
                step is Plan.Restart && !restarted -> {
                    restarted = true
                    partial.delete()
                }

                else -> {
                    failure = when (step) {
                        is Plan.Write -> null
                        is Plan.Restart -> DownloadFailure.Server(step.status)
                        is Plan.Fail -> step.failure
                    }
                    finished = true
                }
            }
        }
        return failure
    }

    private sealed interface Plan {
        /** Write the body to the file; after [write], the file is complete. */
        data class Write(val append: Boolean) : Plan

        /** The response doesn't continue the file: delete it and ask for the whole file. */
        data class Restart(val status: Int) : Plan

        data class Fail(val failure: DownloadFailure) : Plan
    }

    /** What to do with a response to a request from byte [from] of a [size]-byte file. */
    private fun plan(response: ModelResponse, from: Long, size: Long): Plan = when (response.status) {
        HttpURLConnection.HTTP_OK -> when {
            // The whole file; the server ignored the Range (or none was sent).
            response.contentLength >= 0 && response.contentLength != size -> Plan.Fail(
                DownloadFailure.Server(response.status),
            )

            else -> Plan.Write(append = false)
        }

        HttpURLConnection.HTTP_PARTIAL -> {
            val range = ContentRange.parse(response.contentRange)
            if (range?.continues(from, size) == true) {
                Plan.Write(append = true)
            } else {
                Plan.Restart(response.status)
            }
        }

        // The Range is past what the server has: the partial file isn't this one.
        HTTP_RANGE_NOT_SATISFIABLE -> Plan.Restart(response.status)

        else -> Plan.Fail(DownloadFailure.Server(response.status))
    }

    /** Copies the body into [partial]: [Plan.Write] when the file is complete, else [Plan.Fail]. */
    private suspend fun write(
        response: ModelResponse,
        partial: File,
        append: Boolean,
        size: Long,
        onProgress: suspend (DownloadProgress) -> Unit,
    ): Plan {
        var written = if (append) partial.length() else 0L
        val step = maxOf(size / PROGRESS_STEPS, MIN_PROGRESS_STEP_BYTES)
        var nextReport = written
        val buffer = ByteArray(BUFFER_BYTES)
        FileOutputStream(partial, append).use { out ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = response.body.read(buffer)
                if (read < 0) break
                if (written + read > size) {
                    out.close()
                    partial.delete()
                    return Plan.Fail(DownloadFailure.Server(response.status))
                }
                out.write(buffer, 0, read)
                written += read
                if (written >= nextReport) {
                    onProgress(DownloadProgress.Downloading(written, size))
                    nextReport = written + step
                }
            }
            out.fd.sync()
        }
        onProgress(DownloadProgress.Downloading(written, size))
        return if (written == size) {
            Plan.Write(append)
        } else {
            Plan.Fail(DownloadFailure.Network("Ended at $written of $size bytes"))
        }
    }

    /** `Content-Range: bytes <start>-<end>/<total>`. */
    internal data class ContentRange(val start: Long, val end: Long, val total: Long) {
        /** Whether this is the rest of a [size]-byte file from byte [from]. */
        fun continues(from: Long, size: Long): Boolean = start == from && end == size - 1 && total == size

        companion object {
            private val FORMAT = Regex("""bytes (\d+)-(\d+)/(\d+)""")

            fun parse(header: String?): ContentRange? {
                val match = header?.trim()?.let(FORMAT::matchEntire) ?: return null
                val (start, end, total) = match.destructured
                return ContentRange(start.toLong(), end.toLong(), total.toLong())
            }
        }
    }

    companion object {
        const val PARTIAL_SUFFIX = ".tmp"

        /** Left free after the download, so the phone isn't filled to the last byte. */
        const val FREE_SPACE_MARGIN_BYTES = 100L * 1024 * 1024

        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val BUFFER_BYTES = 256 * 1024
        private const val PROGRESS_STEPS = 200
        private const val MIN_PROGRESS_STEP_BYTES = 1024L * 1024
    }
}

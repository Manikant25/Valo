package com.manikant.valo.ai.llm

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * What a model file must be, from the model catalogue (#46): its size and the SHA-256 that Hugging
 * Face publishes for it (the LFS object id).
 */
data class ModelIntegrity(val sha256: String, val sizeBytes: Long) {
    init {
        require(SHA256_HEX.matches(sha256)) { "sha256 must be 64 lowercase hex digits" }
        require(sizeBytes > 0) { "sizeBytes must be positive" }
    }

    private companion object {
        val SHA256_HEX = Regex("[0-9a-f]{64}")
    }
}

/**
 * A model file isn't the one expected: wrong size or wrong SHA-256. Thrown before any runtime
 * opens it. Delete the file and download it again; loading it on another backend won't help.
 *
 * @property actualSha256 null when the size was already wrong, so the file wasn't hashed.
 */
class ModelIntegrityException(
    val path: String,
    val expected: ModelIntegrity,
    val actualSizeBytes: Long,
    val actualSha256: String?,
) : IOException(
    if (actualSha256 == null) {
        "Model file $path is $actualSizeBytes bytes, expected ${expected.sizeBytes}"
    } else {
        "Model file $path has SHA-256 $actualSha256, expected ${expected.sha256}"
    },
)

/**
 * A model file that hashed to [sha256] when it had this size and modification time. A file that
 * still has both is taken to be unchanged, so it isn't hashed again.
 */
data class VerifiedModelFile(val path: String, val sizeBytes: Long, val lastModifiedMillis: Long, val sha256: String)

/** Remembers which model files were verified, so a warm load doesn't hash gigabytes again. */
interface VerifiedModelStore {
    fun read(path: String): VerifiedModelFile?

    fun write(file: VerifiedModelFile)

    fun clear(path: String)
}

/** A [VerifiedModelStore] that lasts as long as the process. */
class InMemoryVerifiedModelStore : VerifiedModelStore {
    private val files = mutableMapOf<String, VerifiedModelFile>()

    @Synchronized
    override fun read(path: String): VerifiedModelFile? = files[path]

    @Synchronized
    override fun write(file: VerifiedModelFile) {
        files[file.path] = file
    }

    @Synchronized
    override fun clear(path: String) {
        files.remove(path)
    }
}

/**
 * Checks a model file against its [ModelIntegrity] before a runtime opens it. A runtime given a
 * file that isn't a model can do worse than throw: on a debuggable Android build LiteRT-LM 0.20.1
 * aborts the process inside GPU init (#72). The size is checked first; the file is then hashed in
 * 1 MiB chunks on [ioDispatcher] (cancellable between chunks), unless [store] says this file, with
 * the same size and modification time, already matched.
 */
class ModelFileVerifier(
    private val store: VerifiedModelStore = InMemoryVerifiedModelStore(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /** How a verification passed. */
    enum class Result {
        /** The file was hashed and matched. */
        Hashed,

        /** The store had this file, unchanged since it last matched; it wasn't read. */
        Cached,
    }

    /** Throws [ModelIntegrityException] if [file] isn't [expected], and [IOException] if it can't be read. */
    suspend fun verify(file: File, expected: ModelIntegrity): Result = withContext(ioDispatcher) {
        val path = file.absolutePath
        val size = file.length()
        if (size != expected.sizeBytes) throw ModelIntegrityException(path, expected, size, actualSha256 = null)
        val lastModified = file.lastModified()
        val known = store.read(path)
        if (known == VerifiedModelFile(path, size, lastModified, expected.sha256)) return@withContext Result.Cached

        val actual = sha256(file)
        if (actual != expected.sha256) {
            store.clear(path)
            throw ModelIntegrityException(path, expected, size, actual)
        }
        store.write(VerifiedModelFile(path, size, lastModified, actual))
        Result.Hashed
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        file.inputStream().use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString(separator = "") { "%02x".format(it) }
    }

    private companion object {
        const val BUFFER_BYTES = 1 shl 20
    }
}

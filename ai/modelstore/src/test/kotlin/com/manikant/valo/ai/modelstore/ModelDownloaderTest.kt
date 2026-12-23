package com.manikant.valo.ai.modelstore

import com.manikant.valo.ai.llm.ModelIntegrity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.random.Random

class ModelDownloaderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val content = Random(seed = 46).nextBytes(3 * 1024 * 1024 + 17)
    private val model = testModel(content)
    private val dir by lazy { File(folder.root, "models") }

    @Test
    fun aFreshDownloadIsVerifiedAndMovedIntoPlace() = runTest {
        val server = FakeServer(content)

        val result = downloader(server).download(model)

        val file = (result as DownloadResult.Done).file
        assertEquals(File(dir, model.fileName), file)
        assertArrayEquals(content, file.readBytes())
        assertFalse(File(dir, model.fileName + ".tmp").exists())
        assertEquals(listOf(0L), server.requestedFrom)
    }

    @Test
    fun aPartialFileIsResumedWithARangeRequest() = runTest {
        dir.mkdirs()
        File(dir, model.fileName + ".tmp").writeBytes(content.copyOf(1_000_000))
        val server = FakeServer(content)

        val result = downloader(server).download(model)

        assertTrue(result is DownloadResult.Done)
        assertEquals(listOf(1_000_000L), server.requestedFrom)
        assertArrayEquals(content, File(dir, model.fileName).readBytes())
    }

    @Test
    fun aConnectionThatDropsKeepsThePartialFileAndTheNextTryResumes() = runTest {
        val dropping = FakeServer(content, dropAfterBytes = 2_000_000)

        val first = downloader(dropping).download(model)

        assertTrue((first as DownloadResult.Failed).failure is DownloadFailure.Network)
        assertTrue(first.failure.retryable)
        val partial = File(dir, model.fileName + ".tmp")
        assertEquals(2_000_000L, partial.length())

        val server = FakeServer(content)
        val second = downloader(server).download(model)

        assertTrue(second is DownloadResult.Done)
        assertEquals(listOf(2_000_000L), server.requestedFrom)
        assertArrayEquals(content, File(dir, model.fileName).readBytes())
    }

    @Test
    fun aServerThatIgnoresTheRangeSendsTheWholeFileAndItIsWrittenFromTheStart() = runTest {
        dir.mkdirs()
        File(dir, model.fileName + ".tmp").writeBytes(content.copyOf(500_000))
        val server = FakeServer(content, honoursRange = false)

        val result = downloader(server).download(model)

        assertTrue(result is DownloadResult.Done)
        assertArrayEquals(content, File(dir, model.fileName).readBytes())
    }

    @Test
    fun aContentRangeThatDoesNotContinueTheFileRestartsFromZero() = runTest {
        dir.mkdirs()
        File(dir, model.fileName + ".tmp").writeBytes(content.copyOf(500_000))
        // First answer: 206 from the wrong offset. Then a normal server.
        val server = FakeServer(content, wrongRangeOnce = true)

        val result = downloader(server).download(model)

        assertTrue(result is DownloadResult.Done)
        assertEquals(listOf(500_000L, 0L), server.requestedFrom)
        assertArrayEquals(content, File(dir, model.fileName).readBytes())
    }

    @Test
    fun aHashMismatchDeletesTheFileAndFails() = runTest {
        val tampered = content.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        val server = FakeServer(tampered)

        val result = downloader(server).download(model)

        assertEquals(DownloadResult.Failed(DownloadFailure.Corrupt), result)
        assertFalse(DownloadFailure.Corrupt.retryable)
        assertFalse(File(dir, model.fileName).exists())
        assertFalse(File(dir, model.fileName + ".tmp").exists())
    }

    @Test
    fun aServerThatSendsMoreBytesThanTheCatalogueSaysIsStopped() = runTest {
        val server = FakeServer(content + byteArrayOf(1, 2, 3), declareLength = false)

        val result = downloader(server).download(model)

        assertTrue((result as DownloadResult.Failed).failure is DownloadFailure.Server)
        assertFalse(File(dir, model.fileName + ".tmp").exists())
    }

    @Test
    fun aWholeFileOfTheWrongLengthIsNotDownloaded() = runTest {
        val server = FakeServer(content.copyOf(content.size - 1))

        val result = downloader(server).download(model)

        assertEquals(DownloadResult.Failed(DownloadFailure.Server(200)), result)
    }

    @Test
    fun notEnoughFreeSpaceFailsBeforeAnyRequest() = runTest {
        val server = FakeServer(content)

        val result = downloader(server, freeBytes = content.size.toLong()).download(model)

        val needed = content.size + ModelDownloader.FREE_SPACE_MARGIN_BYTES
        assertEquals(DownloadResult.Failed(DownloadFailure.NotEnoughSpace(needed)), result)
        assertTrue(server.requestedFrom.isEmpty())
    }

    @Test
    fun theFreeSpaceCheckCountsOnlyTheBytesStillToCome() = runTest {
        dir.mkdirs()
        File(dir, model.fileName + ".tmp").writeBytes(content.copyOf(3_000_000))
        val free = content.size - 3_000_000L + ModelDownloader.FREE_SPACE_MARGIN_BYTES

        val result = downloader(FakeServer(content), freeBytes = free).download(model)

        assertTrue(result is DownloadResult.Done)
    }

    @Test
    fun aServerErrorIsRetryable() = runTest {
        val result = downloader(ModelSource { _, _ -> response(503, ByteArray(0)) }).download(model)

        val failure = (result as DownloadResult.Failed).failure
        assertEquals(DownloadFailure.Server(503), failure)
        assertTrue(failure.retryable)
    }

    @Test
    fun aBlockedRedirectFailsWithoutRetrying() = runTest {
        val result = downloader(ModelSource { _, _ -> throw BlockedHostException("example.com") }).download(model)

        val failure = (result as DownloadResult.Failed).failure
        assertEquals(DownloadFailure.BlockedHost("example.com"), failure)
        assertFalse(failure.retryable)
    }

    @Test
    fun aFileAlreadyInPlaceIsNotDownloadedAgain() = runTest {
        dir.mkdirs()
        File(dir, model.fileName).writeBytes(content)
        val server = FakeServer(content)

        val result = downloader(server).download(model)

        assertTrue(result is DownloadResult.Done)
        assertTrue(server.requestedFrom.isEmpty())
    }

    @Test
    fun progressIsReportedThenVerifying() = runTest {
        val seen = mutableListOf<DownloadProgress>()

        downloader(FakeServer(content)).download(model) { seen += it }

        val downloading = seen.filterIsInstance<DownloadProgress.Downloading>()
        assertTrue(downloading.size > 1)
        assertEquals(content.size.toLong(), downloading.last().downloadedBytes)
        assertEquals(DownloadProgress.Verifying, seen.last())
    }

    @Test
    fun cancellingKeepsThePartialFile() = runTest {
        val server = FakeServer(content)
        var job: kotlinx.coroutines.Job? = null
        try {
            coroutineScope {
                job = launch {
                    downloader(server).download(model) { progress ->
                        if (progress is DownloadProgress.Downloading && progress.downloadedBytes > 1_000_000) {
                            this@coroutineScope.cancel()
                        }
                    }
                }
            }
        } catch (_: CancellationException) {
            // Expected.
        }

        assertTrue(job!!.isCancelled)
        val partial = File(dir, model.fileName + ".tmp")
        assertTrue(partial.length() in 1_000_001L until content.size.toLong())
        assertFalse(File(dir, model.fileName).exists())
    }

    @Test
    fun contentRangeIsParsed() {
        assertEquals(
            ModelDownloader.ContentRange(1000, 1099, 2_588_147_712),
            ModelDownloader.ContentRange.parse("bytes 1000-1099/2588147712"),
        )
        assertEquals(null, ModelDownloader.ContentRange.parse("bytes 1000-1099/*"))
        assertEquals(null, ModelDownloader.ContentRange.parse(null))
    }

    private fun downloader(source: ModelSource, freeBytes: Long = Long.MAX_VALUE) =
        ModelDownloader(source, dir, freeSpace = { freeBytes }, ioDispatcher = Dispatchers.Unconfined)

    /**
     * Serves [bytes] like Hugging Face's CDN: `Range: bytes=N-` gets a 206 with a matching
     * `Content-Range`, unless told to misbehave.
     */
    private class FakeServer(
        private val bytes: ByteArray,
        private val honoursRange: Boolean = true,
        private val dropAfterBytes: Int? = null,
        private var wrongRangeOnce: Boolean = false,
        private val declareLength: Boolean = true,
    ) : ModelSource {
        val requestedFrom = mutableListOf<Long>()

        override fun open(url: String, fromByte: Long): ModelResponse {
            assertEquals("https://huggingface.co/test/model/resolve/${"a".repeat(40)}/model.litertlm", url)
            requestedFrom += fromByte
            val total = bytes.size.toLong()
            val misplaced = fromByte > 0 && wrongRangeOnce
            if (misplaced) wrongRangeOnce = false
            return when {
                // A 206 that starts 10 bytes before where the file ends.
                misplaced -> partial(fromByte - 10, total)

                fromByte > 0 && honoursRange -> partial(fromByte, total)

                else -> ModelResponse(200, if (declareLength) total else -1, null, slice(bytes))
            }
        }

        private fun partial(start: Long, total: Long): ModelResponse {
            val body = slice(bytes.copyOfRange(start.toInt(), bytes.size))
            return ModelResponse(206, total - start, "bytes $start-${total - 1}/$total", body)
        }

        private fun slice(body: ByteArray): InputStream {
            val drop = dropAfterBytes ?: return ByteArrayInputStream(body)
            return object : InputStream() {
                private val inner = ByteArrayInputStream(body)
                private var served = 0

                override fun read(): Int = throw UnsupportedOperationException()

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (served >= drop) throw IOException("connection reset")
                    val n = inner.read(b, off, minOf(len, drop - served))
                    if (n > 0) served += n
                    return n
                }
            }
        }
    }

    private companion object {
        fun response(status: Int, body: ByteArray) =
            ModelResponse(status, body.size.toLong(), null, ByteArrayInputStream(body))

        fun testModel(content: ByteArray) = ModelCatalog.GEMMA_4_E2B.copy(
            id = "test",
            fileName = "model.litertlm",
            repo = "test/model",
            commit = "a".repeat(40),
            integrity = ModelIntegrity(sha256(content), content.size.toLong()),
        )

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

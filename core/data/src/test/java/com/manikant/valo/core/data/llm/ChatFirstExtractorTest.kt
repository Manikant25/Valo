package com.manikant.valo.core.data.llm

import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.llm.LlmExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/** Extraction gives way to chat questions on the shared model (#282). */
class ChatFirstExtractorTest {

    private val request = ExtractionRequest(
        rawMessage(
            SourceType.SMS,
            "AX-TESTBK-T",
            "Rs.500.00 debited from A/c XX0000.",
            Instant.parse("2026-03-20T10:00:00Z"),
        ),
        emptyList(),
    )

    /** An extractor whose every call waits until the test finishes it, counting starts and stops. */
    private class HeldExtractor : LlmExtractor {
        var started = 0
        var cancelled = 0
        var next = CompletableDeferred<LlmExtraction?>()

        override suspend fun extract(request: ExtractionRequest): LlmExtraction? {
            started++
            try {
                return next.await()
            } catch (e: CancellationException) {
                cancelled++
                next = CompletableDeferred()
                throw e
            }
        }
    }

    @Test
    fun `an extraction waits while a chat question runs`() = runTest {
        val chats = MutableStateFlow(1)
        val inner = HeldExtractor()
        val result = async { ChatFirstExtractor(inner, chats).extract(request) }
        runCurrent()
        assertEquals("nothing starts during the question", 0, inner.started)

        chats.value = 0
        runCurrent()
        assertEquals(1, inner.started)
        inner.next.complete(null)
        runCurrent()
        assertTrue(result.isCompleted)
        assertNull(result.await())
    }

    @Test
    fun `a question stops the running extraction, which runs again after it`() = runTest {
        val chats = MutableStateFlow(0)
        val inner = HeldExtractor()
        val result = async { ChatFirstExtractor(inner, chats).extract(request) }
        runCurrent()
        assertEquals(1, inner.started)

        chats.value = 1
        runCurrent()
        assertEquals("stopped for the question", 1, inner.cancelled)
        assertFalse(result.isCompleted)
        assertEquals("not started again during the question", 1, inner.started)

        chats.value = 0
        runCurrent()
        assertEquals(2, inner.started)
        val answer = extraction()
        inner.next.complete(answer)
        runCurrent()
        assertSame(answer, result.await())
    }

    @Test
    fun `cancelling the caller still cancels the extraction`() = runTest {
        val chats = MutableStateFlow(0)
        val inner = HeldExtractor()
        val result = async { ChatFirstExtractor(inner, chats).extract(request) }
        runCurrent()
        result.cancel()
        runCurrent()
        assertTrue(result.isCancelled)
        assertEquals(1, inner.cancelled)
        assertEquals(1, inner.started)
    }

    private fun extraction() = LlmExtraction(
        isTxn = true,
        kind = null,
        amount = "500.00",
        direction = null,
        accountLast4 = "0000",
        merchant = null,
        refNo = null,
        balance = null,
        date = null,
    )
}

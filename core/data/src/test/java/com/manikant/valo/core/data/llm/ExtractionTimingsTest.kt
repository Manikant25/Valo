package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** #298: each message's extraction, part by part. */
class ExtractionTimingsTest {

    private val message = rawMessage(
        SourceType.SMS,
        "AX-KESTRL-S",
        "Rs.1200.00 debited from A/c XX4410 at CORNER CAFE on 02-Apr-26.",
        Instant.parse("2026-04-02T10:00:00+05:30"),
    )
    private val request = ExtractionRequest(message, emptyList())
    private val valid = """{"is_txn": false}"""

    private val heard = mutableListOf<ExtractionTimings>()

    private fun TestScope.extractor(engine: FakeLlmEngine) = OnDeviceLlmExtractor(
        engine,
        TestPrompts.s1,
        StandardTestDispatcher(testScheduler),
        timeout = 10.seconds,
        messagesPerSession = 2,
        timings = { heard += it },
        nanoTime = { testScheduler.currentTime * 1_000_000 },
    )

    @Test
    fun `a message's turn is timed from send to first and last piece, with the runtime's counters`() = runTest {
        val stats = GenerationStats(
            prefillTokens = 300,
            decodeTokens = 40,
            timeToFirstTokenMs = 0.0,
            prefillTokensPerSecond = 600.0,
            decodeTokensPerSecond = 20.0,
        )
        val engine = FakeLlmEngine(reply = { listOf("{\"is_txn\"", ": false}") }, chunkDelayMillis = 700, stats = stats)

        extractor(engine).extract(request)

        val timings = heard.single()
        assertEquals(ExtractionOutcome.PARSED, timings.outcome)
        assertEquals(700L to 1_400L, timings.firstTokenMs to timings.turnMs)
        assertEquals(2, timings.pieces)
        assertEquals(1_400L, timings.totalMs)
        val parts = timings.breakdown()
        assertEquals(700L, parts["decode_ms"])
        assertEquals(500L, parts["prefill_ms"])
        assertEquals(200L, parts["before_prefill_ms"], "first token past the runtime's prefill")
        assertEquals(300, parts["prefill_tokens"])
        assertEquals(20.0, parts["decode_tok_s"])
        assertEquals(valid.length, timings.replyChars)
        assertEquals(message.body.length < timings.promptChars, true)
    }

    @Test
    fun `each message says which turn of its session it was`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf(valid) })
        val extractor = extractor(engine)

        repeat(5) { extractor.extract(request) }

        assertEquals(3, engine.opened.size)
        assertEquals(listOf(1, 2, 1, 2, 1), heard.map { it.sessionTurn })
        assertTrue(heard.all { "session_open_ms" in it.breakdown() && "fork_ms" !in it.breakdown() })
    }

    @Test
    fun `without runtime counters, their parts are left out`() = runTest {
        extractor(FakeLlmEngine(reply = { listOf(valid) })).extract(request)

        val parts = heard.single().breakdown()
        assertFalse("prefill_ms" in parts || "prefill_tokens" in parts || "before_prefill_ms" in parts)
        assertEquals(0L, parts["ttft_ms"])
    }

    @Test
    fun `invalid, timed-out, cancelled and failed messages are timed too`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf("not json") })
        val extractor = extractor(engine)
        extractor.extract(request)

        engine.chunkDelayMillis = 60_000
        assertNull(extractor.extract(request))

        engine.chunkDelayMillis = 5_000
        val running = async { extractor.extract(request) }
        advanceTimeBy(1_000)
        runCurrent()
        running.cancel()
        running.join()

        engine.chunkDelayMillis = 0
        engine.failure = IllegalStateException("native")
        runCatching { extractor.extract(request) }

        assertEquals(
            listOf(
                ExtractionOutcome.INVALID,
                ExtractionOutcome.TIMEOUT,
                ExtractionOutcome.CANCELLED,
                ExtractionOutcome.ERROR,
            ),
            heard.map { it.outcome },
        )
        assertEquals(10_000L, heard[1].turnMs)
        assertNull(heard[1].firstTokenMs)
    }

    private fun assertEquals(expected: Any?, actual: Any?, message: String) =
        org.junit.Assert.assertEquals(message, expected, actual)
}

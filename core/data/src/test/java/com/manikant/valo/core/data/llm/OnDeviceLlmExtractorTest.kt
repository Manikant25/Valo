package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import com.manikant.valo.domain.ingest.llm.ExtractionExample
import com.manikant.valo.domain.ingest.llm.ExtractionJson
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.ExtractionTurn
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class OnDeviceLlmExtractorTest {

    private val message = rawMessage(
        SourceType.SMS,
        "AX-TIDEBK-T",
        "Rs.35000.00 paid from A/c XX9363 to ARJUN MEHTA via NetBanking on 20-Mar-26. Ref 600210721189.",
        Instant.parse("2026-03-20T10:00:00+05:30"),
    )
    private val request = ExtractionRequest(message, emptyList())

    private val validReply = """{"is_txn": true, "kind": "INTERNAL_TRANSFER", "amount": "35000.00",
        |"direction": "DEBIT", "account_last4": "9363", "merchant": "ARJUN MEHTA", "ref_no": "600210721189",
        |"balance": null, "date": "20-Mar-26"}
    """.trimMargin()

    private fun TestScope.extractor(engine: FakeLlmEngine, messagesPerSession: Int = 1) = OnDeviceLlmExtractor(
        engine,
        TestPrompts.s1,
        StandardTestDispatcher(testScheduler),
        timeout = 10.seconds,
        messagesPerSession = messagesPerSession,
    )

    @Test
    fun `valid JSON is read, on a fresh prefilled session per message`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf(validReply.take(20), validReply.drop(20)) })
        val extractor = extractor(engine)

        val answer = extractor.extract(request)!!
        assertEquals(
            LlmExtraction(
                isTxn = true,
                kind = TxnKind.INTERNAL_TRANSFER,
                amount = "35000.00",
                direction = Direction.DEBIT,
                accountLast4 = "9363",
                merchant = "ARJUN MEHTA",
                refNo = "600210721189",
                balance = null,
                date = "20-Mar-26",
            ),
            answer,
        )
        extractor.extract(request)

        assertEquals(2, engine.opened.size)
        assertTrue("no forks (#298)", engine.forks.isEmpty())
        engine.opened.forEach { session ->
            assertTrue(session.options.prefillSystemPrompt && session.options.constrainedOutput)
            assertEquals(TestPrompts.s1.system, session.options.systemPrompt)
            assertEquals(SessionState.Closed, session.state)
        }
        val options = engine.opened.first().generationOptions.single()
        assertEquals(TestPrompts.s1.schema to 160, options.jsonSchema to options.maxOutputTokens)
        assertTrue(engine.opened.first().prompts.single().endsWith("Message:\n" + message.body))
    }

    @Test
    fun `a session reads its messages as turns one after another, then a fresh one opens`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf(validReply) })
        val extractor = extractor(engine, messagesPerSession = 3)

        repeat(4) { extractor.extract(request) }

        assertEquals(2, engine.opened.size)
        val (first, second) = engine.opened
        assertEquals(3, first.prompts.size)
        assertEquals("full after three messages", SessionState.Closed, first.state)
        assertEquals("kept for the next message", SessionState.Ready, second.state)
        extractor.close()
        assertEquals(SessionState.Closed, second.state)
    }

    @Test
    fun `long messages roll over to a fresh session before the context fills`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf(validReply) })
        val extractor = extractor(engine, messagesPerSession = 5)
        val long = ExtractionRequest(message.copy(body = "x".repeat(3_000)), emptyList())

        repeat(3) { extractor.extract(long) }

        assertEquals("two fit in one session, the third doesn't", 2, engine.opened.size)
        assertEquals(2, engine.opened.first().prompts.size)
    }

    @Test
    fun `invalid JSON keeps the session, a timed-out turn closes it`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf("not json") })
        val extractor = extractor(engine, messagesPerSession = 5)

        assertNull(extractor.extract(request))
        engine.reply = { listOf(validReply) }
        extractor.extract(request)
        assertEquals(1, engine.opened.size)

        engine.chunkDelayMillis = 60_000
        assertNull(extractor.extract(request))
        assertEquals(SessionState.Closed, engine.opened.single().state)

        engine.chunkDelayMillis = 0
        assertEquals("35000.00", extractor.extract(request)!!.amount)
        assertEquals("the next message opens a new session", 2, engine.opened.size)
    }

    @Test
    fun `invalid JSON is no answer`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf("""{"amount": "35000.00""") })
        assertNull(extractor(engine).extract(request))
        engine.reply = { listOf("""{"amount": "35000.00"}""") }
        assertNull("is_txn is required", extractor(engine).extract(request))
        engine.reply = { listOf("""{"is_txn": true, "kind": "LOTTERY", "direction": "SIDEWAYS"}""") }
        val odd = extractor(engine).extract(request)!!
        assertNull(odd.kind)
        assertNull(odd.direction)
    }

    @Test
    fun `a turn that runs out of time is no answer, and the next message still runs`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf(validReply) }, chunkDelayMillis = 60_000)
        val extractor = extractor(engine)

        assertNull(extractor.extract(request))
        assertEquals(SessionState.Closed, engine.opened.single().state)

        engine.chunkDelayMillis = 0
        assertEquals("35000.00", extractor.extract(request)!!.amount)
        assertEquals("the next message opens its own session", 2, engine.opened.size)
    }

    @Test
    fun `cancelling the caller cancels the turn and closes its session`() = runTest {
        val engine = FakeLlmEngine(reply = { listOf(validReply) }, chunkDelayMillis = 5_000)
        val extractor = extractor(engine)
        val running = async { extractor.extract(request) }
        advanceTimeBy(1_000)
        runCurrent()
        running.cancel()
        runCurrent()
        assertTrue(runCatching { running.await() }.exceptionOrNull() is CancellationException)
        assertEquals(SessionState.Closed, engine.opened.single().state)

        engine.chunkDelayMillis = 0
        assertEquals("35000.00", extractor.extract(request)!!.amount)
    }

    @Test
    fun `a runtime error is thrown, not taken for no answer`() = runTest {
        val engine = FakeLlmEngine(failure = IllegalStateException("native failure"))
        val error = runCatching { extractor(engine).extract(request) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals(SessionState.Closed, engine.opened.single().state)
    }

    @Test
    fun `same-sender examples go ahead of the message with their answers`() = runTest {
        val example = ExtractionExample(
            "Rs.100.00 paid from A/c XX9363 to RAVI via NetBanking on 19-Mar-26.",
            LlmExtraction(true, TxnKind.PURCHASE, "100.00", Direction.DEBIT, "9363", "RAVI", null, null, "19-Mar-26"),
        )
        val turn = ExtractionTurn.of(ExtractionRequest(message, listOf(example)))
        assertTrue(turn.indexOf(example.text) < turn.indexOf(message.body))
        assertTrue(turn.contains(""""amount":"100.00""""))
        assertEquals(example.answer, ExtractionJson.parse(ExtractionJson.print(example.answer)))
    }
}

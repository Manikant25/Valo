package com.manikant.valo.ai.assistant

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.ai.llm.Token
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each question's stage times (#282), on a fake clock the fake model moves forward. */
class QuestionTimingsTest {

    private val ledger = ToolLedger(
        snapshot = LedgerSnapshot(
            instruments = emptyList(),
            transactions = emptyList(),
            links = emptyList(),
            homeCurrency = Currency.INR,
            zone = TimeZone.of("Asia/Kolkata"),
        ),
        today = LocalDate(2026, 12, 19),
        style = NumberingStyle.Indian,
    )

    private val spendCall = """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}"""

    /** Milliseconds on the fake clock. */
    private var now = 0L
    private val timings = mutableListOf<QuestionTimings>()

    private fun engine(llm: TimedFakeLlm) = LocalModelEngine(
        llm,
        { ledger },
        toolDispatcher = UnconfinedTestDispatcher(),
        prepareDispatcher = UnconfinedTestDispatcher(),
        timings = { timings += it },
        nanoTime = { now * NANOS },
        routeObvious = false,
    )

    @Test
    fun `a question's load, open, pick, tool and answer are timed in order`() = runTest {
        val llm = TimedFakeLlm(
            Scripted(spendCall, firstMs = 300, perPieceMs = 10),
            Scripted("You've spent nothing this month.", firstMs = 120, perPieceMs = 5),
        )
        engine(llm).ask(AssistantRequest("How much did I spend this month?")).toList()

        val t = timings.single()
        assertEquals(
            listOf(
                Stage.LEDGER,
                Stage.CONTEXT,
                Stage.MODEL_LOAD,
                Stage.SESSION_OPEN,
                Stage.TURN,
                Stage.TOOL,
                Stage.TURN,
                Stage.CHECK,
            ),
            t.stages.map { it.stage }.distinctUntilChanged(),
        )
        assertEquals(listOf(TurnKind.PICK, TurnKind.ANSWER), t.turns.map { it.kind })
        val pick = t.turns[0]
        assertTrue(pick.constrained.not())
        assertEquals(300L, pick.firstTokenMs)
        assertEquals(120L, t.turns[1].firstTokenMs)
        val b = t.breakdown()
        assertEquals(LOAD_MS, b["model_load_ms"])
        assertEquals(OPEN_MS, b["session_open_ms"])
        assertEquals(OPEN_MS, t.sessionOpenMs)
        assertNull("nothing was prepared before the first question", t.sessionReady)
        assertEquals(0L, b["session_wait_ms"])
        assertEquals(300L, b["pick_ttft_ms"])
        assertEquals(500.0.toLong(), b["pick_prefill_ms"])
        assertEquals(0, b["retry_turns"])
        // First words: load + open + the pick turn + the answer's first piece.
        val pickMs = t.stages.first { it.turn?.kind == TurnKind.PICK }.ms
        assertEquals(LOAD_MS + OPEN_MS + pickMs + 120, t.firstAnswerMs)
        assertEquals(t.totalMs, b["total_ms"])
    }

    @Test
    fun `the next question waits only for what is left of its background open`() = runTest {
        val llm = TimedFakeLlm(
            Scripted(spendCall, firstMs = 10, perPieceMs = 0),
            Scripted("Nothing this month.", firstMs = 10, perPieceMs = 0),
            Scripted(spendCall, firstMs = 10, perPieceMs = 0),
            Scripted("Nothing this month.", firstMs = 10, perPieceMs = 0),
        )
        val engine = engine(llm)
        engine.ask(AssistantRequest("How much did I spend this month?")).toList()
        // The background open ran (on the unconfined dispatcher) as the first question ended.
        engine.ask(AssistantRequest("And this month?")).toList()

        val second = timings[1]
        assertEquals(true, second.sessionReady)
        assertEquals(OPEN_MS, second.sessionOpenMs)
        assertEquals(0L, second.breakdown()["session_open_ms"])
        assertEquals(0L, second.breakdown()["model_load_ms"])
        assertFalse(second.stages.any { it.stage == Stage.MODEL_LOAD })
    }

    @Test
    fun `getting ready while the user types leaves the first question no load and no open`() = runTest {
        val llm = TimedFakeLlm(
            Scripted(spendCall, firstMs = 10, perPieceMs = 0),
            Scripted("Nothing this month.", firstMs = 10, perPieceMs = 0),
        )
        val engine = engine(llm)
        engine.prepare()
        assertTrue(llm.isLoaded)
        engine.ask(AssistantRequest("How much did I spend this month?")).toList()

        val t = timings.single()
        assertEquals(true, t.sessionReady)
        assertEquals(OPEN_MS, t.sessionOpenMs)
        assertFalse(t.stages.any { it.stage == Stage.MODEL_LOAD || it.stage == Stage.SESSION_OPEN })
        assertEquals(listOf(TurnKind.PICK, TurnKind.ANSWER), t.turns.map { it.kind })
    }

    @Test
    fun `an answer with a number from nowhere times its retry turn`() = runTest {
        val llm = TimedFakeLlm(
            Scripted(spendCall, firstMs = 10, perPieceMs = 0),
            Scripted("You spent ₹9,999 this month.", firstMs = 10, perPieceMs = 0),
            Scripted("You've spent nothing this month.", firstMs = 40, perPieceMs = 0),
        )
        engine(llm).ask(AssistantRequest("How much did I spend this month?")).toList()

        val t = timings.single()
        assertEquals(listOf(TurnKind.PICK, TurnKind.ANSWER, TurnKind.RETRY_GROUNDING), t.turns.map { it.kind })
        assertEquals(1, t.breakdown()["retry_turns"])
        assertEquals(40L, t.breakdown()["retry_ms"])
    }

    @Test
    fun `a question Valo declines at once still reports its time`() = runTest {
        val llm = TimedFakeLlm()
        engine(llm).ask(AssistantRequest("How much will I spend by the end of the month?")).toList()

        val t = timings.single()
        assertTrue(t.stages.isEmpty())
        assertEquals(0L, t.totalMs)
    }

    private fun <T> List<T>.distinctUntilChanged(): List<T> = filterIndexed { i, v -> i == 0 || this[i - 1] != v }

    private class Scripted(val reply: String, val firstMs: Long, val perPieceMs: Long)

    /** A model whose turns take the scripted times on the test's clock; loads and opens take fixed times. */
    private inner class TimedFakeLlm(vararg replies: Scripted) : LlmEngine {
        private val queue = ArrayDeque(replies.toList())
        override val capabilities =
            LlmCapabilities(constrainedJson = false, forkReusesCache = false, reportsStats = true)
        override var isLoaded = false

        override suspend fun load() {
            now += LOAD_MS
            isLoaded = true
        }

        override suspend fun unload() {
            isLoaded = false
        }

        override fun close() = Unit

        override suspend fun openSession(options: SessionOptions): LlmSession {
            now += OPEN_MS
            return Session()
        }

        inner class Session : LlmSession {
            override var state = SessionState.Ready

            override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
                val next = queue.removeFirst()
                now += next.firstMs
                next.reply.chunked(PIECE).forEachIndexed { i, piece ->
                    if (i > 0) now += next.perPieceMs
                    emit(Token(piece))
                }
            }

            override suspend fun fork(): LlmSession = Session()

            override suspend fun tokenCount(): Int = 0

            override fun lastStats() = GenerationStats(
                prefillTokens = 250,
                decodeTokens = 20,
                timeToFirstTokenMs = 0.0,
                prefillTokensPerSecond = 500.0,
                decodeTokensPerSecond = 25.0,
            )

            override fun close() {
                state = SessionState.Closed
            }
        }
    }

    private companion object {
        const val NANOS = 1_000_000L
        const val LOAD_MS = 2_000L
        const val OPEN_MS = 1_500L
        const val PIECE = 6
    }
}

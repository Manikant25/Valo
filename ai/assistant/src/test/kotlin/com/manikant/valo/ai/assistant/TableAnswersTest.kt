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
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tables on request (#274) that came out as prose on the phone: a month-by-month breakdown (the
 * period check took its month names for another period), two periods compared, and a breakdown of
 * two periods side by side, which no one tool gives. The app writes each; the model only picks a
 * tool, or isn't asked at all.
 */
class TableAnswersTest {
    private val zone = TimeZone.of("Asia/Kolkata")
    private val account = Instrument("acct", InstrumentType.BANK_ACCOUNT, null, null, "Savings", null, null, null, true)

    private fun spend(id: String, month: Int, day: Int, rupees: Long, category: String) = Transaction(
        id = id,
        instrumentId = "acct",
        kind = TxnKind.PURCHASE,
        amount = Money.ofMajor(rupees, Currency.INR),
        direction = Direction.DEBIT,
        occurredAt = LocalDate(2026, month, day).atStartOfDayIn(zone),
        merchantId = "shop",
        counterparty = null,
        categoryId = category,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )

    /** October to December: groceries every month, fuel in October and December, travel in November. */
    private fun ledger(today: LocalDate = LocalDate(2026, 12, 31)) = ToolLedger(
        snapshot = LedgerSnapshot(
            instruments = listOf(account),
            transactions = listOf(
                spend("a", 10, 5, 9_000, "groceries"),
                spend("b", 10, 9, 3_000, "fuel"),
                spend("c", 11, 5, 7_000, "groceries"),
                spend("d", 11, 9, 2_000, "travel"),
                spend("e", 12, 5, 6_000, "groceries"),
                spend("f", 12, 9, 1_000, "fuel"),
            ),
            links = emptyList(),
            homeCurrency = Currency.INR,
            zone = zone,
        ),
        today = today,
        style = NumberingStyle.Indian,
    )

    private fun engine(llm: ScriptedLlm, today: LocalDate = LocalDate(2026, 12, 31)) = LocalModelEngine(
        llm,
        { ledger(today) },
        contexts = TurnContextSource.BASIC,
        toolDispatcher = UnconfinedTestDispatcher(),
        prepareDispatcher = UnconfinedTestDispatcher(),
    )

    private suspend fun LocalModelEngine.answer(question: String): AssistantAnswer =
        (ask(AssistantRequest(question)).toList().last() as AssistantEvent.Answered).answer

    @Test
    fun `a month-by-month table is written by the app, its months not taken for another period`() = runTest {
        val call = """{"tool": "query_money", "args": {"range": {"last": 3, "unit": "month"}, "group_by": "month"}}"""
        val llm = ScriptedLlm(call, "You spent a lot, mostly in October.")
        val answer = engine(llm).answer("Show my spending month by month for the last three months in a table.")
        assertEquals(
            listOf(
                "Here's your spending month by month from 1 Oct to 31 Dec, **₹28,000** in all:",
                "",
                "| Month | Amount |",
                "| --- | ---: |",
                "| Oct 2026 | ₹12,000 |",
                "| Nov 2026 | ₹9,000 |",
                "| Dec 2026 | ₹7,000 |",
            ).joinToString("\n"),
            answer.text,
        )
        // The model only picked the tool.
        assertEquals(1, llm.prompts.size)
    }

    @Test
    fun `two periods compared are a table of both totals and the change`() = runTest {
        val call = """{"tool": "compare_periods", "args": {"range_a": {"month": 10, "year": 2026}, """ +
            """"range_b": {"month": 11, "year": 2026}, "view": "spent"}}"""
        val llm = ScriptedLlm(call, "October was higher.")
        val answer = engine(llm).answer("Compare October and November in a table.")
        assertEquals(
            listOf(
                "Here's how 1 Oct – 31 Oct compares with 1 Nov – 30 Nov:",
                "",
                "| Period | Spent |",
                "| --- | ---: |",
                "| 1 Oct – 31 Oct | ₹12,000 |",
                "| 1 Nov – 30 Nov | ₹9,000 |",
                "| Change | ₹3,000 more (33%) |",
            ).joinToString("\n"),
            answer.text,
        )
    }

    @Test
    fun `a month still running is said to cover fewer days`() = runTest {
        val call = """{"tool": "compare_periods", "args": """ +
            """{"range_a": "this_month", "range_b": "last_month", "view": "spent"}}"""
        val llm = ScriptedLlm(call, "December is lower so far.")
        val answer = engine(llm, today = LocalDate(2026, 12, 19))
            .answer("Compare this month with last month in a table.")
        val note = "One of them is still going, so they cover different days so far: 19 and 30."
        assertTrue(answer.text, answer.text.endsWith(note))
    }

    @Test
    fun `a breakdown of two periods is one table side by side, with no model turn`() = runTest {
        val llm = ScriptedLlm()
        val answer = engine(llm).answer("Show my spending by category for October and November as a table.")
        assertEquals(
            listOf(
                "Here's your spending by category, October and November side by side:",
                "",
                "| Category | October | November |",
                "| --- | ---: | ---: |",
                "| Groceries | ₹9,000 | ₹7,000 |",
                "| Fuel | ₹3,000 | – |",
                "| Travel | – | ₹2,000 |",
                "| **Total** | **₹12,000** | **₹9,000** |",
            ).joinToString("\n"),
            answer.text,
        )
        assertEquals(0, llm.prompts.size)
        // Both breakdowns are the answer's tool runs, for "How Valo got this".
        assertEquals(listOf("get_total_spend", "get_total_spend"), answer.toolRuns.map { it.call.name })
    }

    @Test
    fun `asked to explain, a side-by-side table says what moved most and which period came to more`() = runTest {
        val llm = ScriptedLlm()
        val answer = engine(llm).answer(
            "Compare my spending by category for October and November in a table, and explain the biggest changes.",
        )
        assertTrue(
            answer.text,
            answer.text.startsWith("Here's your spending by category, October and November side by side:"),
        )
        assertTrue(
            answer.text,
            answer.text.endsWith(
                listOf(
                    "| **Total** | **₹12,000** | **₹9,000** |",
                    "",
                    "What changed most:",
                    "- **Fuel**: ₹3,000 in October, none in November",
                    "- **Groceries**: down from ₹9,000 to ₹7,000",
                    "- **Travel**: none in October, ₹2,000 in November",
                    "",
                    "Overall you spent less in November: ₹9,000, against ₹12,000 in October.",
                ).joinToString("\n"),
            ),
        )
        assertEquals(0, llm.prompts.size)
    }

    @Test
    fun `the later period asked first still comes second, so a note's change goes the right way`() = runTest {
        val llm = ScriptedLlm()
        val answer = engine(llm).answer(
            "Compare November with October by category in a table and explain the biggest changes.",
        )
        assertTrue(answer.text, "| Category | October | November |" in answer.text)
        assertTrue(answer.text, "- **Groceries**: down from ₹9,000 to ₹7,000" in answer.text)
        val overall = "Overall you spent less in November: ₹9,000, against ₹12,000 in October."
        assertTrue(answer.text, overall in answer.text)
        assertEquals(0, llm.prompts.size)
    }

    @Test
    fun `two periods compared with an explanation are broken down by category, to say what changed`() = runTest {
        val llm = ScriptedLlm()
        val answer = engine(llm).answer("Compare October and November in a table and explain the biggest changes.")
        assertTrue(answer.text, "| Category | October | November |" in answer.text)
        assertTrue(answer.text, "What changed most:" in answer.text)
        assertEquals(0, llm.prompts.size)
    }

    @Test
    fun `asked to explain, a month-by-month table gives the highest, the lowest and the biggest change`() = runTest {
        val call = """{"tool": "query_money", "args": {"range": {"last": 3, "unit": "month"}, "group_by": "month"}}"""
        val llm = ScriptedLlm(call, "You spent a lot, mostly in October.")
        val answer = engine(llm)
            .answer("Show my spending month by month for the last three months in a table and explain the changes.")
        val note = "Your highest month was Oct 2026 at ₹12,000, and your lowest was Dec 2026 at ₹7,000. " +
            "The biggest change came from Oct 2026 to Nov 2026, down from ₹12,000 to ₹9,000."
        assertTrue(answer.text, answer.text.endsWith("| Dec 2026 | ₹7,000 |\n\n$note"))
        assertEquals(1, llm.prompts.size)
    }

    @Test
    fun `asked to explain, one period's breakdown names the biggest groups`() = runTest {
        val call = """{"tool": "get_total_spend", "args": """ +
            """{"range": {"month": 10, "year": 2026}, "view": "spent", "group_by": "category"}}"""
        val llm = ScriptedLlm(call, "Mostly groceries.")
        val answer = engine(llm).answer("Show my October spending by category as a table and explain it.")
        assertTrue(answer.text, answer.text.endsWith("\n\nGroceries was the biggest at ₹9,000, then Fuel at ₹3,000."))
    }

    @Test
    fun `without an explanation asked for, a table comes alone`() = runTest {
        val call = """{"tool": "query_money", "args": {"range": {"last": 3, "unit": "month"}, "group_by": "month"}}"""
        val answer = engine(ScriptedLlm(call, "Prose."))
            .answer("Show my spending month by month for the last three months in a table.")
        assertTrue(answer.text, answer.text.endsWith("| Dec 2026 | ₹7,000 |"))
    }

    @Test
    fun `month by month by category is one table, a column per month, with no model turn`() = runTest {
        val llm = ScriptedLlm()
        val answer = engine(
            llm,
        ).answer("Show my spending by category month by month for the last three months in a table.")
        assertEquals(
            listOf(
                "Here's your spending by category, month by month from 1 Oct to 31 Dec:",
                "",
                "| Category | Oct 2026 | Nov 2026 | Dec 2026 |",
                "| --- | ---: | ---: | ---: |",
                "| Groceries | ₹9,000 | ₹7,000 | ₹6,000 |",
                "| Fuel | ₹3,000 | – | ₹1,000 |",
                "| Travel | – | ₹2,000 | – |",
                "| **Total** | **₹12,000** | **₹9,000** | **₹7,000** |",
            ).joinToString("\n"),
            answer.text,
        )
        assertEquals(0, llm.prompts.size)
        assertEquals(3, answer.toolRuns.size)
    }

    @Test
    fun `asked to explain, month by month by category says what changed from the first month to the last`() = runTest {
        val answer = engine(ScriptedLlm()).answer(
            "Give me a month by month breakdown of my spending for the last three months by category " +
                "in a table, and explain each big change.",
        )
        val note = listOf(
            "From Oct 2026 to Dec 2026, what changed most:",
            "- **Groceries**: down from ₹9,000 to ₹6,000",
            "- **Fuel**: down from ₹3,000 to ₹1,000",
            "",
            "Overall you spent less in Dec 2026: ₹7,000, against ₹12,000 in Oct 2026.",
        ).joinToString("\n")
        assertTrue(answer.text, answer.text.endsWith(note))
    }

    @Test
    fun `a rolling range cuts its first and last months to it`() = runTest {
        // The last two months on 19 December: 20 October to 19 December. October's spends were on the 5th and 9th.
        val answer = engine(ScriptedLlm(), today = LocalDate(2026, 12, 19))
            .answer("Show my spending by category month by month for the last two months in a table.")
        val lead = "Here's your spending by category, month by month from 20 Oct to 19 Dec:"
        assertTrue(answer.text, answer.text.startsWith(lead))
        assertTrue(answer.text, "| Category | Oct 2026 | Nov 2026 | Dec 2026 |" in answer.text)
        assertTrue(answer.text, "| Groceries | – | ₹7,000 | ₹6,000 |" in answer.text)
    }

    @Test
    fun `a month wholly before the records has no column`() = runTest {
        // The last three months on 19 December start on 20 September; the records start in October.
        val answer = engine(ScriptedLlm(), today = LocalDate(2026, 12, 19))
            .answer("Show my spending by category month by month for the last three months in a table.")
        assertTrue(
            answer.text,
            answer.text.startsWith("Here's your spending by category, month by month from 1 Oct to 19 Dec:"),
        )
        assertTrue(answer.text, "| Category | Oct 2026 | Nov 2026 | Dec 2026 |" in answer.text)
    }

    @Test
    fun `more months than a phone can show are left to the month table`() = runTest {
        val call = """{"tool": "query_money", "args": {"range": {"last": 12, "unit": "month"}, "group_by": "month"}}"""
        val llm = ScriptedLlm(call, "Prose.")
        engine(llm).answer("Show my spending by category month by month for the last 12 months in a table.")
        assertEquals(1, llm.prompts.size)
    }

    @Test
    fun `two periods without a breakdown are left to the tool loop`() = runTest {
        val call = """{"tool": "compare_periods", "args": {"range_a": {"month": 10, "year": 2026}, """ +
            """"range_b": {"month": 11, "year": 2026}, "view": "spent"}}"""
        val llm = ScriptedLlm(call, "October was higher.")
        engine(llm).answer("Compare October and November in a table.")
        // The model picked the tool: no side-by-side breakdown was run.
        assertEquals(1, llm.prompts.size)
    }

    private class ScriptedLlm(vararg replies: String) : LlmEngine {
        private val queue = ArrayDeque(replies.toList())
        val prompts = mutableListOf<String>()

        override val capabilities =
            LlmCapabilities(constrainedJson = false, forkReusesCache = true, reportsStats = false)
        override var isLoaded = false

        override suspend fun load() {
            isLoaded = true
        }

        override suspend fun unload() {
            isLoaded = false
        }

        override fun close() = Unit

        override suspend fun openSession(options: SessionOptions): LlmSession = Session()

        inner class Session : LlmSession {
            override var state: SessionState = SessionState.Ready

            override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
                prompts += prompt
                queue.removeFirst().chunked(CHUNK).forEach { emit(Token(it)) }
            }

            override suspend fun fork(): LlmSession = Session()

            override suspend fun tokenCount(): Int = 0

            override fun lastStats(): GenerationStats? = null

            override fun close() {
                state = SessionState.Closed
            }
        }

        private companion object {
            const val CHUNK = 6
        }
    }
}

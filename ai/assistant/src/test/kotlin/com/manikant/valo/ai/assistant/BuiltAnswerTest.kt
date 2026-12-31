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
 * The answers the app writes itself in the tool loop ([BuiltAnswer]): the biggest few, a table on
 * request and an exclusion that found nothing to leave out, plus the filler line, the month-end
 * decline and the guard against an empty answer. The model only picks the tool here.
 */
class BuiltAnswerTest {

    private val today = LocalDate(2026, 12, 19)
    private val zone = TimeZone.of("Asia/Kolkata")
    private val account = Instrument("acct", InstrumentType.BANK_ACCOUNT, null, null, "Savings", null, null, null, true)
    private val spendCall = """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}"""

    private fun ledger(transactions: List<Transaction>) = ToolLedger(
        snapshot = LedgerSnapshot(
            instruments = listOf(account),
            transactions = transactions,
            links = emptyList(),
            homeCurrency = Currency.INR,
            zone = zone,
        ),
        today = today,
        style = NumberingStyle.Indian,
    )

    private suspend fun LocalModelEngine.events(question: String): List<AssistantEvent> =
        ask(AssistantRequest(question)).toList()

    /** December with one spend: groceries ₹2,500 on the 5th. */
    private val oneLedger: ToolLedger by lazy { ledger(busyLedger.snapshot.transactions.take(1)) }

    /** December with six spends: two with no payee (an EMI and an "other"), no rent. */
    private val busyLedger: ToolLedger by lazy {
        fun spend(id: String, day: Int, rupees: Long, category: String, merchant: String?, kind: TxnKind) = Transaction(
            id = id,
            instrumentId = "acct",
            kind = kind,
            amount = Money.ofMajor(rupees, Currency.INR),
            direction = Direction.DEBIT,
            occurredAt = LocalDate(2026, 12, day).atStartOfDayIn(zone),
            merchantId = merchant,
            counterparty = null,
            categoryId = category,
            refNo = null,
            balanceAfter = null,
            confidence = 1f,
            note = null,
        )
        val txns = listOf(
            spend("groceries", 5, 2_500, "groceries", "freshmart", TxnKind.PURCHASE),
            spend("emi", 10, 8_500, "emi_loans", null, TxnKind.EMI),
            spend("shoes", 12, 4_200, "shopping", "trendloft", TxnKind.PURCHASE),
            spend("dinner", 14, 650, "food_delivery", "bhookh", TxnKind.PURCHASE),
            spend("unknown", 15, 12_000, "other", null, TxnKind.PURCHASE),
            spend("fuel", 16, 1_800, "fuel", "fuelpoint", TxnKind.PURCHASE),
        )
        ledger(txns)
    }

    private fun engine(
        llm: ScriptedLlm,
        ledger: ToolLedger = busyLedger,
        contexts: TurnContextSource = TurnContextSource.BASIC,
    ) = LocalModelEngine(
        llm,
        { ledger },
        contexts = contexts,
        toolDispatcher = UnconfinedTestDispatcher(),
        prepareDispatcher = UnconfinedTestDispatcher(),
    )

    @Test
    fun `the biggest five are the five largest payments, written by the app with payee and date`() = runTest {
        val llm = ScriptedLlm(spendCall, "The top expenses are 'other' and 'EMIs and loans'.")
        val events = engine(llm).events("What are my top 5 expenses this month?")

        val run = events.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
        assertEquals("query_money", run.call.name)
        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals(
            listOf(
                "You've spent **₹29,650** this month. Here are your five biggest expenses:",
                "",
                "1. **₹12,000** on 15 Dec (no payee name)",
                "2. **₹8,500** on 10 Dec (EMIs and loans, no payee name)",
                "3. **₹4,200** to trendloft on 12 Dec",
                "4. **₹2,500** to freshmart on 5 Dec",
                "5. **₹1,800** to fuelpoint on 16 Dec",
            ).joinToString("\n"),
            answer.text,
        )
        // Written from the result: the model only picked the tool, and every figure is grounded.
        assertEquals(1, llm.prompts.size)
        assertEquals(answer.text, events.filterIsInstance<AssistantEvent.AnswerDelta>().joinToString("") { it.text })
        val sources = GroundingChecker.sources(
            "What are my top 5 expenses this month?",
            answer.context,
            answer.toolRuns,
        )
        assertTrue(GroundingChecker.check(answer.text, sources).grounded)
    }

    @Test
    fun `fewer payments than asked for are all listed, and said to be all`() = runTest {
        val one = engine(ScriptedLlm(spendCall), oneLedger).events("my 3 biggest payments this month").last()
            as AssistantEvent.Answered
        assertEquals(
            "You've spent **₹2,500** this month, and this is your only one:\n\n1. **₹2,500** to freshmart on 5 Dec",
            one.answer.text,
        )
        // EMIs aren't purchases: five are left.
        val ten = engine(
            ScriptedLlm(spendCall),
        ).events("top ten purchases this month").last() as AssistantEvent.Answered
        assertTrue(
            ten.answer.text,
            ten.answer.text.startsWith(
                "You've spent **₹21,150** this month, across only five purchases. Here they are",
            ),
        )
        assertTrue(ten.answer.text.endsWith("5. **₹650** to bhookh on 14 Dec"))
    }

    @Test
    fun `a table on request is built from the result's groups`() = runTest {
        val byCategory = """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", """ +
            """"group_by": "category"}}"""
        val llm = ScriptedLlm(byCategory, "Your spending came to ₹29,650.")
        val events = engine(llm).events("Show my spending by category this month as a table")

        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals(
            listOf(
                "Here's your spending by category this month, **₹29,650** in all:",
                "",
                "| Category | Amount |",
                "| --- | ---: |",
                "| Other | ₹12,000 |",
                "| EMIs and loans | ₹8,500 |",
                "| Shopping | ₹4,200 |",
                "| Groceries | ₹2,500 |",
                "| Fuel | ₹1,800 |",
                "| Food delivery | ₹650 |",
            ).joinToString("\n"),
            answer.text,
        )
        assertEquals(1, llm.prompts.size)
        val table = AnswerMarkdown.parse(answer.text).filterIsInstance<MarkdownBlock.Table>().single()
        assertEquals(6, table.rows.size)
        assertEquals(listOf(false, true), table.numeric)
    }

    @Test
    fun `a table request with no groups in the result is left to the model`() = runTest {
        val llm = ScriptedLlm(spendCall, "You've spent ₹29,650 this month.")
        val events = engine(llm).events("Show my spending this month as a table")

        assertEquals("You've spent ₹29,650 this month.", (events.last() as AssistantEvent.Answered).answer.text)
        assertEquals(2, llm.prompts.size)
    }

    @Test
    fun `an exclusion that found nothing to leave out says so plainly`() = runTest {
        val llm =
            ScriptedLlm(spendCall, "You spent ₹29,650 excluding rent. That's what the spending was for that period.")
        val events = engine(
            llm,
            contexts = SnapshotContextSource(),
        ).events("How much did I spend this month excluding rent?")

        val run = events.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
        assertEquals("₹0", run.json["left_out"]?.toString()?.trim('"'))
        assertEquals(
            "You spent **₹29,650** this month. I couldn't find any rent in that time, so the total is the same " +
                "with or without it.",
            (events.last() as AssistantEvent.Answered).answer.text,
        )
        assertEquals(1, llm.prompts.size)
    }

    @Test
    fun `a kind of bill with no payee gets the tools' own sentence, without the model`() = runTest {
        // No bills at all in this ledger: the model's "you haven't paid one yet" said more than the records.
        val list = """{"tool": "list_transactions", "args": {"range": "this_month",
            "filter": {"categories": ["bills_utilities"]}, "limit": 5}}"""
        val llm = ScriptedLlm(list, "You haven't paid an electricity bill yet.")
        val events = engine(llm, contexts = SnapshotContextSource()).events("When did I last pay the electricity bill?")

        assertEquals(
            "I couldn't find any electricity bills in your records.",
            (events.last() as AssistantEvent.Answered).answer.text,
        )
        assertEquals(1, llm.prompts.size)
    }

    @Test
    fun `the top few categories are written by the app, biggest first, with their amounts`() = runTest {
        // The model gave the five biggest single payments for "top 5 merchants" (#243 QA-01).
        val call = """{"tool": "query_money", "args": {"range": "this_month", "group_by": "category",
            "sort": "largest", "limit": 3}}"""
        val llm = ScriptedLlm(call, "Your top merchant is the ₹12,000 payment.")
        val text = (
            engine(llm, contexts = SnapshotContextSource()).events("what are my top 3 categories this month")
                .last() as AssistantEvent.Answered
            ).answer.text
        val lines = text.lines()
        assertEquals("You've spent **₹29,650** this month. Here are your top 3 categories:", lines.first())
        assertEquals(listOf("**₹12,000**", "**₹8,500**", "**₹4,200**"), lines.drop(2).map { it.substringAfter(": ") })
        assertEquals(1, llm.prompts.size)
    }

    @Test
    fun `a closing line that only restates the answer is dropped`() = runTest {
        val llm =
            ScriptedLlm(spendCall, "You've spent ₹2,500 this month. That's what the spending was for that period.")
        val events = engine(llm, oneLedger).events("How much did I spend this month?")

        assertEquals("You've spent ₹2,500 this month.", (events.last() as AssistantEvent.Answered).answer.text)
        // What streamed with the filler made way for the answer without it.
        assertTrue(AssistantEvent.AnswerRetracted in events)
    }

    @Test
    fun `a month-end forecast gets the kind decline, without the model`() = runTest {
        val llm = ScriptedLlm()
        val events = engine(llm).events("How much will I spend by the end of this month?")

        val answer = (events.last() as AssistantEvent.Answered).answer
        assertTrue(answer.text.startsWith("I can't predict what you'll spend by the end of the month"))
        assertTrue(llm.prompts.isEmpty())
    }

    @Test
    fun `an answer the model leaves empty fails with a sentence, never a blank`() = runTest {
        val events = engine(ScriptedLlm(spendCall, """{"answer": "  "}"""), oneLedger).events("How much this month?")

        assertEquals(FailureReason.EMPTY_ANSWER, (events.last() as AssistantEvent.Failed).reason)
        assertTrue(events.none { it is AssistantEvent.Answered })
    }

    @Test
    fun `filler is dropped only as a last line with no figure, after another sentence`() {
        assertEquals("You spent ₹500.", withoutFiller("You spent ₹500. That's what the spending was for that period."))
        assertEquals("You spent ₹500.", withoutFiller("You spent ₹500.\nThat's your total for this month."))
        assertEquals(
            "That's how much you spent this month.",
            withoutFiller("That's how much you spent this month."),
        )
        assertEquals(
            "You spent ₹500. That's ₹200 more than last month.",
            withoutFiller("You spent ₹500. That's ₹200 more than last month."),
        )
    }

    /** Replies in order, each streamed in small pieces; records the prompts. */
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

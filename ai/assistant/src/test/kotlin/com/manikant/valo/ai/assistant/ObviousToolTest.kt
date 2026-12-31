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
import com.manikant.valo.domain.tools.PeriodParser
import com.manikant.valo.domain.tools.QuestionTerms
import com.manikant.valo.domain.tools.ResolvedTerm
import com.manikant.valo.domain.tools.ToolLedger
import com.manikant.valo.domain.tools.ToolSchemas
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Questions that can only mean one tool skip the model's tool pick (#282); anything else doesn't. */
class ObviousToolTest {

    private val today = LocalDate(2026, 12, 19)
    private val plain = TurnContext(today = today)

    private fun route(question: String, context: TurnContext = plain) = ObviousTool.route(question, context)

    /** The context the engine builds for [question]: its period, and [terms] as resolved. */
    private fun contextOf(question: String, vararg terms: ResolvedTerm, except: Boolean = false) = plain.copy(
        period = PeriodParser(today, Month.APRIL).parse(question, emptyList()),
        terms = QuestionTerms(question, terms.toList(), except),
    )

    private fun spendCall(question: String, vararg terms: ResolvedTerm) = route(question, contextOf(question, *terms))

    private val food = ResolvedTerm("food", "food", listOf("food_delivery", "dining_out", "groceries"), emptyList())

    @Test
    fun `a plain total names its range, this month when none is said`() {
        val cases = mapOf(
            "How much did I spend this month?" to "this_month",
            "how much have I spent this week" to "this_week",
            "What did I spend last month?" to "last_month",
            "How much did we spend this year?" to "this_year",
            "How much have I spent so far?" to "this_month",
            "How much did I spend today?" to "today",
            "How much did we spend yesterday?" to "yesterday",
            "What did I spend in the last 90 days?" to "last_90_days",
        )
        cases.forEach { (question, range) ->
            val call = checkNotNull(spendCall(question)) { question }
            assertEquals(question, ToolSchemas.GET_TOTAL_SPEND, call.name)
            assertEquals(question, range, call.args.getValue("range").jsonPrimitive.content)
            assertEquals("spent", call.args.getValue("view").jsonPrimitive.content)
        }
    }

    @Test
    fun `a period the range names can't say is left to the tools, which apply the question's own`() {
        listOf("how much I spent in last 6 months", "How much did I spend in November?", "spending past 14 days")
            .forEach { question ->
                val call = checkNotNull(spendCall(question)) { question }
                assertEquals(question, ToolSchemas.GET_TOTAL_SPEND, call.name)
                // The tools set the range from the question's period; the call's own range is only a default.
                assertEquals(question, 1, contextOf(question).period.periods.size)
            }
    }

    @Test
    fun `a period said with on or in is the period, not something bought`() {
        // On 26 December, christmas day is yesterday; the model listed that day's payments without a total.
        val christmas = "what did i spend on christmas day"
        val day = plain.copy(today = LocalDate(2026, 12, 26)).let {
            it.copy(period = PeriodParser(it.today, Month.APRIL).parse(christmas, emptyList()))
        }
        val call = checkNotNull(route(christmas, day))
        assertEquals(ToolSchemas.GET_TOTAL_SPEND, call.name)
        assertEquals("yesterday", call.args.getValue("range").jsonPrimitive.content)
        assertNotNull(spendCall("how much did i spend on 14 november"))
        // Words left after the period still name something the model must work out.
        assertNull(spendCall("how much did i spend on Ravi on christmas day"))
    }

    @Test
    fun `one resolved term goes to the tools as the question's filter`() {
        val call = checkNotNull(spendCall("How much did I spend on food this month?", food))
        assertEquals(ToolSchemas.GET_TOTAL_SPEND, call.name)
        assertEquals("this_month", call.args.getValue("range").jsonPrimitive.content)
        assertNotNull(spendCall("How much on food last month?", food))
    }

    @Test
    fun `averages and weekday splits are spend totals the tools turn into queries`() {
        listOf(
            "average daily spending last month",
            "whats my avg spend per day this month",
            "how much did i spend on weekends this month",
            "weekend spending last month",
        ).forEach { assertNotNull(it, spendCall(it)) }
    }

    @Test
    fun `by category and by merchant are the total's groups`() {
        val byCategory = checkNotNull(spendCall("What did I spend last month, by category?"))
        assertEquals("category", byCategory.args.getValue("group_by").jsonPrimitive.content)
        val byMerchant = checkNotNull(spendCall("How much did I spend this month by merchant?"))
        assertEquals("merchant", byMerchant.args.getValue("group_by").jsonPrimitive.content)
    }

    @Test
    fun `fixed questions with no arguments pick their tool`() {
        assertEquals(ToolSchemas.GET_OWED, route("What do I owe?")?.name)
        assertEquals(ToolSchemas.GET_OWED, route("What do I owe on my cards?")?.name)
        assertEquals(ToolSchemas.GET_RECURRING, route("What subscriptions am I paying for?")?.name)
        assertEquals(ToolSchemas.GET_SAFE_TO_SPEND, route("What's safe to spend right now?")?.name)
        assertEquals(ToolSchemas.GET_PENDING_REFUNDS, route("Any refunds still pending?")?.name)
        assertTrue(route("What do I owe?")!!.args.isEmpty())
    }

    @Test
    fun `anything more goes to the model`() {
        listOf(
            "How much did I spend on Ravi this month?",
            "Did I spend more this month than last month?",
            "How much did I spend this month compared to last month?",
            "How much did I spend this month excluding rent?",
            "What were my biggest payments this week?",
            "Split this month's spending by card and account.",
            "How much have I spent in euros this year?",
            "How much have I spent since my salary came in?",
            "How much can I spend each day until payday?",
            "Which subscriptions got more expensive?",
            "Can I afford ₹8,000 headphones?",
            "How much did I save last month?",
            "How much did I earn last month?",
            "How much will I spend by the end of the month?",
            "What do I owe Ravi?",
            "Where did my money go in the last 30 days, by merchant?",
        ).forEach { assertNull(it, spendCall(it)) }
    }

    @Test
    fun `two terms, an exclusion, two periods or a follow-up go to the model`() {
        val rent = ResolvedTerm("rent", "rent", listOf("rent"), emptyList())
        assertNull(spendCall("How much did I spend on food and rent this month?", food, rent))
        val q = "How much did I spend on food this month?"
        assertNull(route(q, contextOf(q, food, except = true)))
        assertNull(spendCall("How much did I spend this month and last month?"))
        val followUp = contextOf("How much did I spend last month?")
            .copy(history = listOf(ChatTurn("How much on food?", "₹2,000.")))
        assertNull(route("How much did I spend last month?", followUp))
    }

    @Test
    fun `the chat runs the tool itself and the model only answers, in one turn`() = runTest {
        val llm = OneTurnLlm("You've spent nothing this month yet.")
        val engine = LocalModelEngine(
            llm,
            { ledger },
            toolDispatcher = UnconfinedTestDispatcher(),
            prepareDispatcher = UnconfinedTestDispatcher(),
        )
        val events = engine.ask(AssistantRequest("How much did I spend this month?")).toList()

        assertEquals(1, llm.prompts.size)
        val prompt = llm.prompts.single()
        assertTrue(prompt.contains("Question: How much did I spend this month?"))
        assertTrue(prompt.contains("Result of get_total_spend:"))
        assertFalse("no tool-pick examples in an answer turn", prompt.contains("Examples:"))
        assertEquals(listOf(null), llm.schemas)
        assertEquals("get_total_spend", events.filterIsInstance<AssistantEvent.CheckingData>().single().call.name)
        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals("You've spent nothing this month yet.", answer.text)
        assertEquals(1, answer.toolRuns.size)
    }

    private val ledger = ToolLedger(
        snapshot = LedgerSnapshot(
            instruments = emptyList(),
            transactions = emptyList(),
            links = emptyList(),
            homeCurrency = Currency.INR,
            zone = TimeZone.of("Asia/Kolkata"),
        ),
        today = today,
        style = NumberingStyle.Indian,
    )

    /** A model that answers every turn with [reply], noting each prompt and schema. */
    private class OneTurnLlm(private val reply: String) : LlmEngine {
        val prompts = mutableListOf<String>()
        val schemas = mutableListOf<String?>()
        override val capabilities =
            LlmCapabilities(constrainedJson = true, forkReusesCache = false, reportsStats = false)
        override var isLoaded = false

        override suspend fun load() {
            isLoaded = true
        }

        override suspend fun unload() {
            isLoaded = false
        }

        override fun close() = Unit

        override suspend fun openSession(options: SessionOptions): LlmSession = object : LlmSession {
            override var state = SessionState.Ready

            override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
                prompts += prompt
                schemas += options.jsonSchema
                emit(Token(reply))
            }

            override suspend fun fork(): LlmSession = error("no forks")

            override suspend fun tokenCount(): Int = 0

            override fun lastStats(): GenerationStats? = null

            override fun close() {
                state = SessionState.Closed
            }
        }
    }
}

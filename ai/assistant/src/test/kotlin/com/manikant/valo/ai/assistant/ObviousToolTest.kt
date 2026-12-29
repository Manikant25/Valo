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
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Questions that can only mean one tool skip the model's tool pick (#282); anything else doesn't. */
class ObviousToolTest {

    private val today = LocalDate(2026, 12, 19)
    private val plain = TurnContext(today = today)

    private fun route(question: String, context: TurnContext = plain) = ObviousTool.route(question, context)

    @Test
    fun `a plain total names its range, this month when none is said`() {
        val cases = mapOf(
            "How much did I spend this month?" to "this_month",
            "how much have I spent this week" to "this_week",
            "What did I spend last month?" to "last_month",
            "How much did we spend this year?" to "this_year",
            "How much have I spent so far?" to "this_month",
            "How much did I spend today?" to "today",
        )
        cases.forEach { (question, range) ->
            val call = checkNotNull(route(question)) { question }
            assertEquals(question, ToolSchemas.GET_TOTAL_SPEND, call.name)
            assertEquals(question, range, call.args.getValue("range").jsonPrimitive.content)
            assertEquals("spent", call.args.getValue("view").jsonPrimitive.content)
        }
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
            "What did I spend last month, by category?",
            "How much did I spend on food this month?",
            "Did I spend more this month than last month?",
            "How much did I spend in the last 3 months?",
            "How much did I spend in November?",
            "How much did I spend this month excluding rent?",
            "What do I owe Ravi?",
            "How much can I spend each day until payday?",
            "Which subscriptions got more expensive?",
            "Can I afford ₹8,000 headphones?",
        ).forEach { assertNull(it, route(it)) }
    }

    @Test
    fun `a follow-up or a question with resolved terms goes to the model`() {
        val followUp = plain.copy(history = listOf(ChatTurn("How much on food?", "₹2,000.")))
        assertNull(route("How much did I spend last month?", followUp))
        val food = ResolvedTerm("food", "food", listOf("food_delivery"), emptyList())
        val withTerms = plain.copy(terms = QuestionTerms("How much did I spend last month?", listOf(food)))
        assertNull(route("How much did I spend last month?", withTerms))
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

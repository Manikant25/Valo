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
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelEngineTest {

    private val today = LocalDate(2026, 12, 19)
    private val zone = TimeZone.of("Asia/Kolkata")
    private val account = Instrument("acct", InstrumentType.BANK_ACCOUNT, null, null, "Savings", null, null, null, true)
    private val ledger = ToolLedger(
        snapshot = LedgerSnapshot(
            instruments = listOf(account),
            transactions = listOf(
                Transaction(
                    id = "groceries",
                    instrumentId = "acct",
                    kind = TxnKind.PURCHASE,
                    amount = Money.ofMajor(2_500, Currency.INR),
                    direction = Direction.DEBIT,
                    occurredAt = LocalDate(2026, 12, 5).atStartOfDayIn(zone),
                    merchantId = "freshmart",
                    counterparty = null,
                    categoryId = "groceries",
                    refNo = null,
                    balanceAfter = null,
                    confidence = 1f,
                    note = null,
                ),
            ),
            links = emptyList(),
            homeCurrency = Currency.INR,
            zone = zone,
        ),
        today = today,
        style = NumberingStyle.Indian,
    )

    private val spendCall = """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}"""
    private val badCall = """{"tool": "get_total_spend", "args": {"range": "december", "view": "spent"}}"""

    private fun engine(llm: ScriptedLlm, maxToolCalls: Int = LocalModelEngine.MAX_TOOL_CALLS): LocalModelEngine =
        LocalModelEngine(
            llm,
            { ledger },
            maxToolCalls = maxToolCalls,
            toolDispatcher = UnconfinedTestDispatcher(),
            prepareDispatcher = UnconfinedTestDispatcher(),
            // These tests script the model's tool pick; the app-picked tool has its own tests.
            routeObvious = false,
        )

    private suspend fun LocalModelEngine.events(question: String): List<AssistantEvent> =
        ask(AssistantRequest(question)).toList()

    @Test
    fun `a tool call, its result, then a streamed answer`() = runTest {
        val llm = ScriptedLlm(spendCall, "You've spent ₹2,500 this month, all on groceries.")
        val events = engine(llm).events("How much did I spend this month?")

        assertEquals(AssistantEvent.PreparingModel, events.first())
        val checking = events.filterIsInstance<AssistantEvent.CheckingData>().single()
        assertEquals("get_total_spend", checking.call.name)
        val result = events.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
        assertTrue(result is ToolOutcome.Done)
        assertTrue(result.json.toString().contains("₹2,500"))

        val deltas = events.filterIsInstance<AssistantEvent.AnswerDelta>()
        assertTrue("streams in pieces", deltas.size > 1)
        assertEquals("You've spent ₹2,500 this month, all on groceries.", deltas.joinToString("") { it.text })
        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals("You've spent ₹2,500 this month, all on groceries.", answer.text)
        assertEquals(listOf(result), answer.toolRuns)

        assertTrue(llm.prompts[0].endsWith("Question: How much did I spend this month?"))
        assertTrue(llm.prompts[1].startsWith("Result of get_total_spend:"))
    }

    @Test
    fun `a fuzzy word sets the filter the tool runs with, less what the user took out`() = runTest {
        val narrowed = """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", """ +
            """"filter": {"categories": ["food_delivery"]}}}"""
        val llm = ScriptedLlm(narrowed, "₹2,500 on food.", narrowed, "Nothing.")
        val engine = LocalModelEngine(
            llm,
            { ledger },
            contexts = SnapshotContextSource(),
            toolDispatcher = UnconfinedTestDispatcher(),
            routeObvious = false,
        )

        val food = engine.events("How much did I spend on food?")
        val run = food.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
        assertEquals(
            """{"categories":["food_delivery","dining_out","groceries"]}""",
            run.call.args.getValue("filter").toString(),
        )
        assertTrue(run.json.toString().contains("₹2,500"))
        assertTrue(llm.prompts[0].contains("""- food = {"categories":["food_delivery","dining_out","groceries"]}"""))
        val answer = (food.last() as AssistantEvent.Answered).answer
        assertEquals("food", answer.context.terms.terms.single().concept)

        val edited = engine.ask(
            AssistantRequest("How much did I spend on food?", termEdits = mapOf("food" to setOf("groceries"))),
        ).toList()
        val rerun = edited.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
        assertEquals(
            """{"categories":["food_delivery","dining_out"]}""",
            rerun.call.args.getValue("filter").toString(),
        )
        assertTrue(rerun.json.toString().contains("₹0"))
    }

    @Test
    fun `with a grammar the tool pick is constrained, and the answer after a result is free text`() = runTest {
        val llm = ScriptedLlm(spendCall, "You've spent ₹2,500.", constrained = true)
        val events = engine(llm).events("Spent?")

        assertTrue(llm.parents.all { it.options.constrainedOutput })
        assertEquals(listOf(true, false), llm.schemas.map { it != null })
        assertTrue(llm.schemas.first()!!.contains("\"answer\""))
        assertTrue(events.filterIsInstance<AssistantEvent.AnswerDelta>().size > 1)
    }

    @Test
    fun `a payee the user tagged is a word chat knows, a category the grammar allows, and a name the result says`() =
        runTest {
            val gym = ledger.snapshot.transactions.single().copy(
                id = "gym",
                merchantId = "ironworks",
                categoryId = "gym",
            )
            val tagged = ledger.copy(snapshot = ledger.snapshot.copy(transactions = ledger.snapshot.transactions + gym))
            val call = """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", """ +
                """"filter": {"categories": ["gym"]}}}"""
            val llm = ScriptedLlm(call, "₹2,500 on the gym.", constrained = true)
            val engine = LocalModelEngine(
                llm,
                { tagged },
                contexts = SnapshotContextSource(),
                toolDispatcher = UnconfinedTestDispatcher(),
                routeObvious = false,
            )

            val events = engine.events("How much did I spend on gym this month?")

            assertTrue(llm.prompts[0].contains("""- gym = {"categories":["gym"]}"""))
            assertTrue("the grammar lets the filter name the tag", llm.schemas.first()!!.contains("\"gym\""))
            val run = events.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
            assertTrue("ran, not rejected: $run", run is ToolOutcome.Done)
            assertTrue(run.json.toString().contains("₹2,500"))
        }

    @Test
    fun `a constrained direct answer needs no tool, and streams`() = runTest {
        val events = engine(
            ScriptedLlm("""{"answer": "Hi! Ask me about your money."}""", constrained = true),
        ).events("Hi")
        assertEquals("Hi! Ask me about your money.", (events.last() as AssistantEvent.Answered).answer.text)
        assertTrue(events.none { it is AssistantEvent.CheckingData })
        val deltas = events.filterIsInstance<AssistantEvent.AnswerDelta>()
        assertTrue("streams in pieces", deltas.size > 1)
        assertEquals("Hi! Ask me about your money.", deltas.joinToString("") { it.text })
    }

    @Test
    fun `a constrained tool call shows nothing`() = runTest {
        val events = engine(ScriptedLlm(spendCall, "You've spent ₹2,500.", constrained = true)).events("Spent?")
        val checking = events.indexOfFirst { it is AssistantEvent.CheckingData }
        assertTrue(events.subList(0, checking).none { it is AssistantEvent.AnswerDelta })
        assertTrue(AssistantEvent.AnswerRetracted !in events)
    }

    @Test
    fun `an answer written as an answer object after a result streams its words only`() = runTest {
        // How the phone's runtime writes answers after a tool result (#169).
        val answer = """You've spent ₹2,500 this month, all on \"groceries\"."""
        val llm = ScriptedLlm(spendCall, """{"answer": "$answer"}""", constrained = true)
        val events = engine(llm).events("How much did I spend this month?")

        val deltas = events.filterIsInstance<AssistantEvent.AnswerDelta>()
        assertTrue("streams in pieces", deltas.size > 1)
        val words = "You've spent ₹2,500 this month, all on \"groceries\"."
        assertEquals(words, deltas.joinToString("") { it.text })
        assertTrue(deltas.none { '{' in it.text || '\\' in it.text })
        assertEquals(words, (events.last() as AssistantEvent.Answered).answer.text)
        assertTrue(AssistantEvent.AnswerRetracted !in events)
    }

    @Test
    fun `a streamed answer object with a number from nowhere is retracted`() = runTest {
        val llm = ScriptedLlm(spendCall, """{"answer": "You've spent ₹3,100."}""", "You've spent ₹2,500.")
        val events = engine(llm).events("How much did I spend?")

        val retracted = events.indexOf(AssistantEvent.AnswerRetracted)
        assertTrue("retracted", retracted > 0)
        assertTrue(events.subList(0, retracted).any { it is AssistantEvent.AnswerDelta })
        assertEquals("You've spent ₹2,500.", (events.last() as AssistantEvent.Answered).answer.text)
    }

    @Test
    fun `a number from nowhere after the first sentence keeps the sentences before it (#274)`() = runTest {
        val llm = ScriptedLlm(spendCall, "You've spent ₹2,500 this month. That's ₹900 more than usual. Easy does it.")
        val events = engine(llm).events("How much did I spend?")

        val shown = events.filterIsInstance<AssistantEvent.AnswerDelta>().joinToString("") { it.text }
        assertFalse("never shows the stray figure", shown.contains("900"))
        assertTrue(AssistantEvent.AnswerRetracted !in events)
        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals("You've spent ₹2,500 this month.", answer.text)
        assertEquals(Grounding.TRIMMED, answer.grounding)
        // Decoding stopped there: no retry was asked for.
        assertEquals(2, llm.prompts.size)
    }

    @Test
    fun `a number streams only once it is whole`() = runTest {
        val answer = "You've spent ₹2,500 this month."
        val events = engine(ScriptedLlm(spendCall, answer)).events("Spent?")
        var shown = ""
        events.filterIsInstance<AssistantEvent.AnswerDelta>().forEach { delta ->
            shown += delta.text
            assertFalse(
                "shown half a number: $shown",
                shown.endsWith("₹2") || shown.endsWith("₹2,") || shown.endsWith("₹2,5"),
            )
        }
        assertEquals(answer, shown)
    }

    @Test
    fun `an answer cut off by the token ceiling ends at its last whole sentence`() = runTest {
        val long = "You've spent ₹2,500 this month. " + "Groceries took most of it and ".repeat(80)
        val events = engine(ScriptedLlm(spendCall, long)).events("Spent?")
        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals("You've spent ₹2,500 this month.", answer.text)
    }

    @Test
    fun `an answer object cut off before its end is retracted and asked again`() = runTest {
        val llm = ScriptedLlm(spendCall, """{"answer": "You've spent ₹2,5""", "You've spent ₹2,500.")
        val events = engine(llm).events("Spent?")

        val retracted = events.indexOf(AssistantEvent.AnswerRetracted)
        assertTrue("retracted", retracted > 0)
        assertTrue(events.subList(0, retracted).any { it is AssistantEvent.AnswerDelta })
        assertEquals("You've spent ₹2,500.", (events.last() as AssistantEvent.Answered).answer.text)
    }

    @Test
    fun `the model loads once and every question gets its own prefilled session, opened ahead`() = runTest {
        val llm = ScriptedLlm("First answer.", "Second answer.")
        val engine = engine(llm)
        engine.events("One?")
        // The next question's session is open before it's asked.
        assertEquals(2, llm.parents.size)
        val second = engine.events("Two?")

        assertFalse(second.contains(AssistantEvent.PreparingModel))
        assertEquals(1, llm.loads)
        assertTrue("no forks: each fork shares the parent's KV cache (#161)", llm.forks.isEmpty())
        assertEquals(3, llm.parents.size)
        llm.parents.forEach {
            assertTrue(it.options.prefillSystemPrompt)
            assertEquals(PromptBuilder().systemPrompt(), it.options.systemPrompt)
        }
        assertEquals(listOf(SessionState.Closed, SessionState.Closed, SessionState.Ready), llm.parents.map { it.state })
        // Each question's turns ran on its own session.
        assertEquals(listOf(1, 1, 0), llm.parents.map { it.turns })
    }

    @Test
    fun `a prepared session the model lost meanwhile is replaced, loading the model again`() = runTest {
        val llm = ScriptedLlm("One.", "Two.")
        val engine = engine(llm)
        engine.events("One?")
        llm.unload() // e.g. the model failed for extraction and was unloaded

        val again = engine.events("Two?")

        assertEquals(AssistantEvent.PreparingModel, again.first())
        assertTrue(again.last() is AssistantEvent.Answered)
        assertEquals(2, llm.loads)
        assertEquals(SessionState.Closed, llm.parents[1].state)
        assertEquals(1, llm.parents[2].turns)
    }

    @Test
    fun `the asked period goes in the prompt and in the call, whatever range the model wrote`() = runTest {
        // The phone's "last 6 months" ran compare_periods(this_month, last_30_days) (#270).
        val compare = """{"tool": "compare_periods", "args": """ +
            """{"range_a": "this_month", "range_b": "last_30_days", "view": "spent"}}"""
        val llm = ScriptedLlm(compare, "You spent ₹2,500 in the last 15 days.")
        val events = engine(llm).events("how much did I spend in the last 15 days")

        assertTrue(llm.prompts[0].contains("Resolved period (the tools use it): last 15 days (5 Dec – 19 Dec)"))
        val run = events.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
        assertEquals("get_total_spend", run.call.name)
        assertEquals("""{"last":15,"unit":"day"}""", run.call.args.getValue("range").toString())
        assertEquals("You spent ₹2,500 in the last 15 days.", (events.last() as AssistantEvent.Answered).answer.text)
    }

    @Test
    fun `an answer naming another period is asked once more`() = runTest {
        val llm = ScriptedLlm(spendCall, "You spent ₹2,500 this month.", "You spent ₹2,500 in the last 15 days.")
        val events = engine(llm).events("how much did I spend in the last 15 days")

        assertTrue(llm.prompts[2].startsWith("Your answer says this month, but the results are for last 15 days"))
        assertTrue(AssistantEvent.AnswerRetracted in events)
        assertEquals("You spent ₹2,500 in the last 15 days.", (events.last() as AssistantEvent.Answered).answer.text)
    }

    @Test
    fun `a second answer naming another period says what the figures are for`() = runTest {
        val llm = ScriptedLlm(spendCall, "You spent ₹2,500 this month.", "You spent ₹2,500 this month.")
        val events = engine(llm).events("how much did I spend in the last 15 days")

        val answer = (events.last() as AssistantEvent.Answered).answer.text
        assertEquals("These figures are for last 15 days (5 Dec – 19 Dec). You spent ₹2,500 this month.", answer)
        val shown = events.drop(events.lastIndexOf(AssistantEvent.AnswerRetracted) + 1)
        assertEquals(answer, shown.filterIsInstance<AssistantEvent.AnswerDelta>().joinToString("") { it.text })
    }

    @Test
    fun `an answer with no result for the asked period gets one corrected call`() = runTest {
        val llm = ScriptedLlm("""{"answer": "You spent a little."}""", spendCall, "₹2,500 in the last 15 days.")
        val events = engine(llm).events("how much did I spend in the last 15 days")

        assertTrue(llm.prompts[1].startsWith("No result covers last 15 days (5 Dec – 19 Dec)"))
        val run = events.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
        assertEquals("""{"last":15,"unit":"day"}""", run.call.args.getValue("range").toString())
        assertEquals("₹2,500 in the last 15 days.", (events.last() as AssistantEvent.Answered).answer.text)
    }

    @Test
    fun `without a result for the asked period the answer says so plainly`() = runTest {
        val llm = ScriptedLlm("""{"answer": "You spent a little."}""", """{"answer": "You spent a little."}""")
        val events = engine(llm).events("how much did I spend in the last 15 days")

        assertEquals(
            "I couldn't look at last 15 days (5 Dec – 19 Dec) for this. You spent a little.",
            (events.last() as AssistantEvent.Answered).answer.text,
        )
    }

    @Test
    fun `a period starting before the first record says where the records start`() = runTest {
        val llm = ScriptedLlm(spendCall, "You spent ₹2,500 in the last 6 months.")
        val events = engine(llm).events("how much did I spend in the last 6 months")

        assertEquals(
            "You spent ₹2,500 in the last 6 months. " +
                "Your records start on 5 Dec, so this covers only part of that period.",
            (events.last() as AssistantEvent.Answered).answer.text,
        )
    }

    @Test
    fun `a question Valo can't answer yet gets a kind fixed answer, without the model`() = runTest {
        val llm = ScriptedLlm()
        val events = engine(llm).events("how much of my food budget is left this month")

        val answer = (events.last() as AssistantEvent.Answered).answer
        assertTrue(answer.text.startsWith("I can't keep track of budgets yet"))
        assertTrue(answer.toolRuns.isEmpty())
        assertTrue(llm.prompts.isEmpty())
    }

    @Test
    fun `an average question gets the average, never the total under its name`() = runTest {
        // ₹2,500 over 1–19 December is ₹921.05 a week.
        val llm = ScriptedLlm(
            spendCall,
            "You spent ₹2,500 this month.",
            "On average you spent ₹921.05 per week this month.",
        )
        val events = engine(llm).events("what is my average spend per week this month")

        val run = events.filterIsInstance<AssistantEvent.ToolFinished>().single().outcome
        assertEquals("query_money", run.call.name)
        assertTrue(llm.prompts[2].startsWith("Your answer leaves out average per week"))
        assertEquals(
            "On average you spent ₹921.05 per week this month.",
            (events.last() as AssistantEvent.Answered).answer.text,
        )
    }

    @Test
    fun `when the figure is still left out, the answer says it plainly`() = runTest {
        val llm = ScriptedLlm(spendCall, "You spent ₹2,500 this month.", "You spent ₹2,500 this month.")
        val events = engine(llm).events("what is my average spend per week this month")

        assertEquals(
            "Here's what I found for 1 Dec – 19 Dec: average per week ₹921.05.",
            (events.last() as AssistantEvent.Answered).answer.text,
        )
    }

    @Test
    fun `invalid arguments go back to the model once`() = runTest {
        // A question with no period: one with a period would have its range set from the words (#270).
        val llm = ScriptedLlm(badCall, spendCall, "₹2,500.")
        val events = engine(llm).events("How much did I spend?")

        val outcomes = events.filterIsInstance<AssistantEvent.ToolFinished>().map { it.outcome }
        assertTrue(outcomes[0] is ToolOutcome.Rejected)
        assertTrue(outcomes[1] is ToolOutcome.Done)
        assertTrue(llm.prompts[1].contains("invalid_arguments"))
        assertTrue(events.last() is AssistantEvent.Answered)
    }

    @Test
    fun `invalid arguments twice fail the question`() = runTest {
        val events = engine(ScriptedLlm(badCall, badCall)).events("How much did I spend?")
        val failed = events.last() as AssistantEvent.Failed
        assertEquals(FailureReason.INVALID_ARGUMENTS, failed.reason)
        assertEquals(2, failed.toolRuns.size)
    }

    @Test
    fun `a malformed call gets one retry`() = runTest {
        val retried = engine(ScriptedLlm("""{"tool": "get_owed", "args": {""", "Nothing is owed.")).events("Owed?")
        assertTrue(retried.last() is AssistantEvent.Answered)

        val twice = engine(ScriptedLlm("{oops", "{oops again")).events("Owed?")
        assertEquals(FailureReason.MALFORMED_REPLY, (twice.last() as AssistantEvent.Failed).reason)
    }

    @Test
    fun `after the last allowed call the model must answer`() = runTest {
        val llm = ScriptedLlm(spendCall, spendCall, spendCall)
        val events = engine(llm, maxToolCalls = 2).events("Spent?")

        assertTrue(llm.prompts[2].contains("Don't call another tool."))
        assertEquals(2, events.filterIsInstance<AssistantEvent.CheckingData>().size)
        assertEquals(FailureReason.TOO_MANY_TOOL_CALLS, (events.last() as AssistantEvent.Failed).reason)
    }

    @Test
    fun `words streamed before a call are retracted, and the call runs`() = runTest {
        val llm = ScriptedLlm("Sorry, let me check that again. $spendCall", "You've spent ₹2,500.")
        val events = engine(llm).events("Spent?")

        val retracted = events.indexOf(AssistantEvent.AnswerRetracted)
        assertTrue("retracted", retracted > 0)
        assertTrue(events.subList(0, retracted).any { it is AssistantEvent.AnswerDelta })
        assertTrue(events.subList(retracted, events.size).any { it is AssistantEvent.CheckingData })
        assertEquals("You've spent ₹2,500.", (events.last() as AssistantEvent.Answered).answer.text)
    }

    @Test
    fun `a reply that may be a call is held back, then shown whole`() = runTest {
        val events = engine(ScriptedLlm("Reply: Aapne bahut kharch kiya.")).events("Kitna kharcha?")
        val deltas = events.filterIsInstance<AssistantEvent.AnswerDelta>()
        assertEquals(listOf("Aapne bahut kharch kiya."), deltas.map { it.text })
    }

    @Test
    fun `an answer with a number from nowhere is retracted and asked again, naming the number`() = runTest {
        val llm = ScriptedLlm(spendCall, "You've spent ₹3,100.", "You've spent ₹2,500.")
        val events = engine(llm).events("How much did I spend?")

        assertTrue(AssistantEvent.AnswerRetracted in events)
        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals("You've spent ₹2,500.", answer.text)
        assertEquals(Grounding.RETRIED, answer.grounding)
        assertTrue(llm.prompts[2], llm.prompts[2].startsWith("These numbers in your answer aren't in the results"))
        assertTrue(llm.prompts[2], llm.prompts[2].contains("3,100"))
    }

    @Test
    fun `a follow-up sees the earlier exchange, but may not reuse its figures`() = runTest {
        val earlier = ChatTurn("How much did I spend last month?", "You spent ₹3,100 last month.")
        val llm = ScriptedLlm(spendCall, "₹2,500 this month, down from ₹3,100.", "₹2,500 this month.")
        val events = engine(llm).ask(AssistantRequest("And this month?", history = listOf(earlier))).toList()

        assertTrue(llm.prompts[0], llm.prompts[0].contains("User: How much did I spend last month?"))
        assertTrue(llm.prompts[0], llm.prompts[0].contains("Valo: You spent ₹3,100 last month."))
        val answer = (events.last() as AssistantEvent.Answered).answer
        assertEquals("₹2,500 this month.", answer.text)
        assertEquals(Grounding.RETRIED, answer.grounding)
        assertTrue(llm.prompts[2], llm.prompts[2].contains("3,100"))
    }

    @Test
    fun `two answers with numbers from nowhere give the result's figures instead`() = runTest {
        val llm = ScriptedLlm(spendCall, "You've spent ₹3,100.", "About ₹3,000.")
        val answer = (engine(llm).events("How much did I spend?").last() as AssistantEvent.Answered).answer

        assertEquals(Grounding.TEMPLATE, answer.grounding)
        assertTrue(answer.text, answer.text.startsWith("Here's what I found:"))
        assertTrue(answer.text, answer.text.contains("Total: ₹2,500"))
        assertTrue(answer.text, answer.text.contains("Transaction count: 1"))
        assertFalse(answer.text, answer.text.contains("this_month"))
    }

    @Test
    fun `without a result to show, two ungrounded answers fail the question`() = runTest {
        val events = engine(ScriptedLlm("You have ₹9,999 left.", "Still ₹9,999.")).events("Kitna bacha?")
        assertEquals(FailureReason.UNGROUNDED, (events.last() as AssistantEvent.Failed).reason)
    }

    @Test
    fun `stopping a question closes its session only, and the next question works`() = runTest {
        val llm = ScriptedLlm(ScriptedLlm.HANG, "Second answer.")
        val engine = engine(llm)
        val started = CompletableDeferred<Unit>()
        val job = launch(StandardTestDispatcher(testScheduler)) {
            engine.ask(AssistantRequest("Long one?")).collect { started.complete(Unit) }
        }
        testScheduler.advanceUntilIdle()
        started.await()
        job.cancel()
        testScheduler.advanceUntilIdle()

        assertEquals(SessionState.Closed, llm.parents.first().state)
        assertEquals(SessionState.Ready, llm.parents.last().state)
        val next = engine.events("Next?")
        assertTrue(next.last() is AssistantEvent.Answered)
        assertEquals(1, llm.loads)
        assertEquals(1, llm.parents[1].turns)
    }

    @Test
    fun `release unloads the model, and the next question loads it again`() = runTest {
        val llm = ScriptedLlm("One.", "Two.")
        val engine = engine(llm)
        engine.events("One?")
        engine.release()

        assertFalse(llm.isLoaded)
        assertTrue(llm.parents.all { it.state == SessionState.Closed })
        val again = engine.events("Two?")
        assertEquals(AssistantEvent.PreparingModel, again.first())
        assertEquals(2, llm.loads)
        assertEquals(1, llm.parents[2].turns)
    }

    @Test
    fun `a shared model stays loaded on release, which closes the prepared session`() = runTest {
        val llm = ScriptedLlm("One.", "Two.")
        val engine = LocalModelEngine(
            llm,
            { ledger },
            toolDispatcher = UnconfinedTestDispatcher(),
            unloadOnRelease = false,
            prepareDispatcher = UnconfinedTestDispatcher(),
            routeObvious = false,
        )
        engine.events("One?")
        engine.release()

        assertTrue(llm.isLoaded)
        assertTrue(llm.parents.all { it.state == SessionState.Closed })
        assertTrue(engine.events("Two?").last() is AssistantEvent.Answered)
        assertEquals(1, llm.parents[2].turns)
        assertEquals(1, llm.loads)
    }

    /**
     * An [LlmEngine] that replies with [replies] in order, a few characters per token, whichever
     * session asks. [HANG] emits a token and then waits until cancelled, like a long generation.
     */
    private class ScriptedLlm(vararg replies: String, constrained: Boolean = false) : LlmEngine {
        private val queue = ArrayDeque(replies.toList())
        val prompts = mutableListOf<String>()
        val schemas = mutableListOf<String?>()
        val parents = mutableListOf<ScriptedSession>()
        val forks = mutableListOf<ScriptedSession>()
        var loads = 0

        override val capabilities =
            LlmCapabilities(constrainedJson = constrained, forkReusesCache = true, reportsStats = false)
        override var isLoaded = false

        override suspend fun load() {
            if (!isLoaded) loads++
            isLoaded = true
        }

        override suspend fun unload() {
            isLoaded = false
            (parents + forks).forEach { it.close() }
        }

        override fun close() = Unit

        override suspend fun openSession(options: SessionOptions): LlmSession {
            check(isLoaded)
            return ScriptedSession(options).also { parents += it }
        }

        inner class ScriptedSession(val options: SessionOptions) : LlmSession {
            override var state: SessionState = SessionState.Ready

            /** Turns sent on this session. */
            var turns = 0

            override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
                check(state == SessionState.Ready) { "session is $state" }
                prompts += prompt
                turns++
                schemas += options.jsonSchema
                val reply = queue.removeFirst()
                try {
                    if (reply == HANG) {
                        emit(Token("Let me "))
                        awaitCancellation()
                    }
                    reply.chunked(CHUNK).forEach { emit(Token(it)) }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    state = SessionState.Cancelled
                    throw cancelled
                }
            }

            override suspend fun fork(): LlmSession = ScriptedSession(options).also { forks += it }

            override suspend fun tokenCount(): Int = 0

            override fun lastStats(): GenerationStats? = null

            override fun close() {
                state = SessionState.Closed
            }
        }

        companion object {
            const val HANG = "<hang>"
            const val CHUNK = 6
        }
    }

    @Test
    fun `a decline says I, never the tool`() {
        assertEquals(
            "I couldn't find any refunds this year.",
            inFirstPerson("The tool could not find any refunds this year."),
        )
        assertEquals(
            "Sorry, I couldn't find that payment.",
            inFirstPerson("Sorry, the search didn't find that payment."),
        )
        assertEquals("You spent ₹500.", inFirstPerson("You spent ₹500."))
    }
}

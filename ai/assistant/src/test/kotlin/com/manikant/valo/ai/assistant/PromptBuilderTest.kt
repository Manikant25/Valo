package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.InvalidCall
import com.manikant.valo.domain.tools.PeriodParser
import com.manikant.valo.domain.tools.QuestionTerms
import com.manikant.valo.domain.tools.ResolvedTerm
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {

    private val builder = PromptBuilder()
    private val today = LocalDate(2026, 12, 19)

    /** About 150 tokens: the PROJECT §8 money snapshot, as display strings. */
    private val snapshot = listOf(
        "- Spent this month so far: ₹71,374 (92% of spending accounted for)",
        "- Balances: Zenora Salary ••8744 [sal-zen-sav] ₹1,57,983; Kestrel Savings ••8367 [sal-kst-sav] ₹2,38,984",
        "- Owed: Kestrel Credit Card ••8148 [sal-kst-cc] ₹17,559 due 7 Jan; Amberline Card ••9664 [sal-amb-cc] none",
        "- Next due: phone EMI ₹8,500 on 10 Jan. Safe to spend: ₹2,140 a day until payday on 1 Jan",
        "- Goals: Goa trip [goa_trip] ₹60,000 by 30 Jun; Emergency fund [emergency_fund] ₹3,00,000 by 31 Dec",
    ).joinToString("\n")

    private val examples = listOf(
        FewShotExample(
            "How much did I spend on groceries last week?",
            """{"tool": "get_total_spend", "args": {"range": "last_week", "view": "spent", """ +
                """"filter": {"categories": ["groceries"]}}}""",
        ),
        FewShotExample("Failed payment ka paisa wapas aaya kya?", """{"tool": "get_pending_refunds", "args": {}}"""),
        FewShotExample(
            "Is this month worse than last month?",
            """{"tool": "compare_periods", "args": {"range_a": "this_month", "range_b": "last_month", """ +
                """"view": "spent"}}""",
        ),
    )

    private val history = listOf(
        ChatTurn(
            "How much did I spend this month?",
            "You've spent ₹71,374 this month so far: ₹48,210 from your accounts and ₹23,164 on cards. " +
                "That's 92% of your spending accounted for; some cash isn't logged yet.",
        ),
        ChatTurn(
            "And on food?",
            "Food delivery came to ₹6,420 and dining out to ₹3,180 this month, ₹9,600 together on 31 orders.",
        ),
    )

    private val full = TurnContext(
        today = today,
        snapshot = snapshot,
        terms = QuestionTerms(
            "eating out",
            listOf(ResolvedTerm("going_out", "Eating out", listOf("dining_out", "entertainment"), emptyList())),
        ),
        examples = examples,
        notes = listOf("₹8,000 to Ramesh every month is rent", "The Amberline card is my wife's"),
        history = history,
    )

    @Test
    fun `a question's period is one line, only when it names one`() {
        val parser = PeriodParser(today)
        val sixMonths = builder.question(
            "how much I spent in last 6 months",
            TurnContext(today, period = parser.parse("how much I spent in last 6 months")),
        )
        assertTrue(sixMonths.contains("Resolved period (the tools use it): last 6 months (20 Jun – 19 Dec)\n"))
        val compare = builder.question(
            "november vs october",
            TurnContext(today, period = parser.parse("november vs october")),
        )
        assertTrue(
            compare.contains(
                "Resolved period (the tools use it): november (1 Nov – 30 Nov) vs october (1 Oct – 31 Oct)\n",
            ),
        )
        val carried = parser.parse("only groceries", listOf("spent last month"))
        assertTrue(
            builder.question("only groceries", TurnContext(today, period = carried))
                .contains(
                    "Resolved period (the tools use it, from earlier in this chat): last month (1 Nov – 30 Nov)\n",
                ),
        )
        assertFalse(builder.question("what do I owe?", TurnContext(today)).contains("Resolved period"))
        val named = parser.parse("what did I spend last month")
        assertFalse(
            builder.question(
                "what did I spend last month",
                TurnContext(today, period = named),
            ).contains("Resolved period"),
        )
    }

    @Test
    fun `the estimate counts at least what Gemma counted for the S1 tools prompt`() {
        val s1 = checkNotNull(javaClass.getResource("/s1-tools-prompt.txt")).readText()
        // Gemma 4 E2B on the Fold4: 1,247 tokens for this system prompt and question, chat template included.
        assertTrue(EstimatedTokenCounter.count(s1) >= 1_247)
    }

    @Test
    fun `a full question fits the 1,200-token budget without dropping anything`() {
        val question = "Pichle mahine ke comparison mein is mahine eating out pe kitna zyada kharcha hua, aur kyun?"
        val message = builder.question(question, full)
        val tokens = builder.tokens(question, full)
        assertTrue("$tokens tokens", tokens < PromptBuilder.DEFAULT_BUDGET)
        examples.forEach { assertTrue(message.contains(it.question)) }
        history.forEach { assertTrue(message.contains(it.question)) }
        assertTrue(message.contains("Ramesh"))
        assertTrue(message.endsWith("Question: $question"))
    }

    private fun done() = ToolOutcome.Done(ToolCall("get_total_spend"), buildJsonObject { put("total", "₹4,120") })

    @Test
    fun `answer length follows the question, with no word cap (#274)`() {
        val system = builder.systemPrompt()
        assertFalse(system.contains("40 words"))
        assertFalse(system.contains("plain text"))
        assertTrue(builder.toolResult(done(), 2, "Spent?").contains("finish every sentence."))
    }

    @Test
    fun `the tone is warm and human, never a bot's`() {
        val system = builder.systemPrompt()
        assertTrue(system.contains("warm, plain-spoken friend in the user's language"))
        assertTrue(system.contains("no bot phrases or emoji"))
    }

    @Test
    fun `each result tells the model how long this answer should be`() {
        val owed = ToolOutcome.Done(ToolCall("get_owed"), buildJsonObject { put("total_owed", "₹17,559") })
        val figure = builder.toolResult(owed, 2, "What do I owe?")
        assertTrue(figure.contains("Length: one short, warm sentence with the figure in **bold**"))
        val why = builder.toolResult(owed, 2, "Why do I owe so much?")
        assertTrue(why.contains("Length: two to four sentences on why"))
        assertTrue(why.contains("no greeting, praise, filler, sign-off or closing line that restates the answer"))
        assertTrue(why.contains("Talk to the user"))
        assertTrue(builder.toolResult(owed, 0, "What do I owe?").contains("Length: "))
        // Which Markdown fits rides along: a table only for a breakdown.
        assertTrue(builder.toolResult(owed, 2, "What do I owe?").contains("in **bold**"))
        assertFalse(builder.toolResult(owed, 2, "What do I owe?").contains("table"))
        val compared = ToolOutcome.Done(ToolCall("compare_periods"), buildJsonObject { put("change", "₹400") })
        assertTrue(builder.toolResult(compared, 2, "This month vs last?").contains("both totals and the change"))
        val list = ToolOutcome.Done(ToolCall("list_transactions"), buildJsonObject { put("count", 3) })
        assertTrue(builder.toolResult(list, 2, "Show my payments").contains("a table only to compare"))
        val rejected = ToolOutcome.Rejected(ToolCall("get_owed"), InvalidCall("get_owed", emptyList()))
        assertFalse(builder.toolResult(rejected, 2, "What do I owe?").contains("Length: "))
    }

    @Test
    fun `the system prompt is fixed, so the runtime can reuse it for every question`() {
        val system = builder.systemPrompt()
        assertEquals(system, builder.systemPrompt())
        assertFalse(system.contains("2026"))
        assertFalse(system.contains("INR"))
        assertTrue(system.contains("- get_total_spend(range, view, group_by?, filter?)"))
        // Room for the question: the snapshot, three examples, two turns and notes take about 550.
        assertTrue("${EstimatedTokenCounter.count(system)} tokens", EstimatedTokenCounter.count(system) < 700)
    }

    @Test
    fun `today, the snapshot and the question are in the question's message`() {
        val message = builder.question("Kitna bacha hai?", TurnContext(today, snapshot = "- Spent: ₹1,000"))
        val expected = listOf(
            "Today is Saturday 19 Dec 2026.",
            "Money snapshot:",
            "- Spent: ₹1,000",
            "Question: Kitna bacha hai?",
        ).joinToString("\n")
        assertEquals(expected, message)
    }

    @Test
    fun `over budget, history goes first, then examples, then notes, never the snapshot`() {
        val tight = PromptBuilder(budget = EstimatedTokenCounter.count(builder.systemPrompt()) + 250)
        val message = tight.question("What about rent?", full)
        assertFalse(message.contains("Earlier in this chat"))
        assertTrue(message.contains("Money snapshot"))
        assertTrue(message.endsWith("Question: What about rent?"))
        val tokens = tight.tokens("What about rent?", full)
        assertTrue("$tokens tokens", tokens <= tight.budget)
    }

    @Test
    fun `only the last two turns are kept`() {
        val older = ChatTurn("First question?", "First answer.")
        val message = builder.question("Next?", TurnContext(today, history = listOf(older) + history))
        assertFalse(message.contains("First question?"))
        assertTrue(message.contains(history.last().question))
    }

    @Test
    fun `a continued conversation sends its last two exchanges, within the budget`() {
        // A long conversation reopened from the history: six earlier exchanges with long answers.
        val conversation = (1..6).map { turn ->
            ChatTurn(
                "Question $turn: how much went on eating out and groceries in week $turn, and why so much?",
                "Week $turn: eating out came to ₹4,${turn}20 over 9 orders and groceries to ₹6,${turn}80. ".repeat(5),
            )
        }
        val question = "Aur pichle mahine se compare karo?"

        // With only the snapshot besides, both of the last two exchanges fit.
        val light = TurnContext(today, snapshot = snapshot, history = conversation)
        val message = builder.question(question, light)
        assertTrue(message, message.contains("Earlier in this chat:"))
        assertTrue(message.contains(conversation[4].question))
        assertTrue(message.contains(conversation[5].question))
        assertFalse(message.contains(conversation[3].question))
        // Answers are cut, so a long one can't crowd out the snapshot or the question.
        assertFalse(message.contains(conversation[5].answer.trim()))
        assertTrue("${builder.tokens(question, light)} tokens", builder.tokens(question, light) <= builder.budget)

        // With examples, notes and terms too, the older exchange goes, then an example, before the last exchange.
        val heavy = full.copy(history = conversation)
        val crowded = builder.question(question, heavy)
        assertTrue("${builder.tokens(question, heavy)} tokens", builder.tokens(question, heavy) <= builder.budget)
        assertTrue(crowded.contains(conversation[5].question))
        assertFalse(crowded.contains(conversation[4].question))
        assertTrue(crowded.contains(examples[0].question))
        assertFalse(crowded.contains(examples[2].question))
        assertTrue(crowded.contains("Ramesh"))
        assertTrue(crowded.contains("Money snapshot"))
        assertTrue(crowded.endsWith("Question: $question"))
    }

    @Test
    fun `a result tells the model to answer, and the last one forbids another call`() {
        val done = ToolOutcome.Done(ToolCall("get_owed"), buildJsonObject { put("total_owed", "₹17,559") })
        val next = builder.toolResult(done, callsLeft = 2)
        assertTrue(next.startsWith("Result of get_owed:\n" + """{"total_owed":"₹17,559"}""" + "\n"))
        assertTrue(next.contains("or call one more tool"))
        assertTrue(builder.toolResult(done, callsLeft = 0).contains("Don't call another tool."))
        val rejected = ToolOutcome.Rejected(ToolCall("get_owed"), InvalidCall("get_owed", emptyList()))
        assertTrue(builder.toolResult(rejected, callsLeft = 2).contains("arguments fixed"))
    }

    @Test
    fun `an answer is asked for the figures its card leads with, when the result has them`() {
        val owed = ToolOutcome.Done(ToolCall("get_owed"), buildJsonObject { put("total_owed", "₹17,559") })
        assertTrue(builder.toolResult(owed, callsLeft = 2).contains("giving total_owed in words"))

        val fits = buildJsonObject {
            put("price", "₹8,000")
            put("affordable", true)
            put("available_until_payday_before", "₹20,000")
            put("available_until_payday_after", "₹12,000")
        }
        val afford = builder.toolResult(ToolOutcome.Done(ToolCall("check_affordability"), fits), callsLeft = 2)
        assertTrue(afford.contains("giving affordable and available_until_payday_after in words"))

        val noPayday = buildJsonObject {
            put("unavailable", "no_payday")
            put("message", "No regular payday has been found yet.")
        }
        val unavailable = builder.toolResult(ToolOutcome.Done(ToolCall("check_affordability"), noPayday), 2)
        val plain = "Answer the question from this result, or call one more tool if you need it."
        assertTrue(unavailable.contains("\n$plain Length: one short, warm sentence"))

        val spend = ToolOutcome.Done(ToolCall("get_total_spend"), buildJsonObject { put("total", "₹4,120") })
        assertTrue(builder.toolResult(spend, callsLeft = 2).contains("giving total in words"))
        val cashFlow = buildJsonObject {
            put("view", "cash_flow")
            put("money_in", "₹9,000")
        }
        assertFalse(builder.toolResult(ToolOutcome.Done(ToolCall("get_total_spend"), cashFlow), 2).contains("giving"))
    }

    @Test
    fun `refunds of earlier purchases are asked for beside the total (#243 QA-07)`() {
        val spend = buildJsonObject {
            put("total", "-₹375")
            put("refunds_of_earlier_purchases", "₹375")
        }
        val next = builder.toolResult(ToolOutcome.Done(ToolCall("get_total_spend"), spend), callsLeft = 2)
        assertTrue(next.contains("giving total and refunds_of_earlier_purchases in words"))

        // Above zero they're on the card; the words give the total as before.
        val positive = buildJsonObject {
            put("total", "₹1,125")
            put("refunds_of_earlier_purchases", "₹375")
        }
        val plain = builder.toolResult(ToolOutcome.Done(ToolCall("get_total_spend"), positive), callsLeft = 2)
        assertTrue(plain.contains("giving total in words"))
    }

    @Test
    fun `a grouped spend total with earlier refunds still asks for its groups (#359)`() {
        fun grouped(total: String) = buildJsonObject {
            put("total", total)
            put("refunds_of_earlier_purchases", "₹375")
            putJsonArray("by_category") {
                addJsonObject {
                    put("name", "rent")
                    put("amount", "₹24,000")
                }
                addJsonObject {
                    put("name", "fuel")
                    put("amount", "₹6,600")
                }
            }
        }
        val asked = "break it down by category"
        val call = ToolCall("get_total_spend", buildJsonObject { put("group_by", "category") })

        // Below zero: the refunds are said beside the total, and the groups are still asked for.
        val negative = builder.toolResult(ToolOutcome.Done(call, grouped("-₹375")), callsLeft = 2, question = asked)
        assertTrue(negative.contains(""""by_category":[{"name":"rent","amount":"₹24,000"}"""))
        assertTrue(negative.contains("giving total and refunds_of_earlier_purchases in words"))
        assertTrue(negative.contains("Length: two or three sentences or a short list on what stands out"))

        // Above zero (the 90-day follow-up of #359): the total, then what stands out among the groups.
        val positive = builder.toolResult(ToolOutcome.Done(call, grouped("₹30,225")), callsLeft = 2, question = asked)
        assertTrue(positive.contains("giving total in words"))
        assertTrue(positive.contains("Length: two or three sentences or a short list on what stands out"))
        assertFalse(positive.contains("one short, warm sentence"))
        assertTrue(positive.contains("""the key figure in **bold** (never "a total of")"""))

        // Other tools' grouped results keep their prompt as it was.
        val query = ToolOutcome.Done(ToolCall("query_money"), grouped("₹30,225"))
        assertFalse(builder.toolResult(query, callsLeft = 2, question = asked).contains("""(never "a total of")"""))
    }

    @Test
    fun `amounts with no exchange rate are asked for beside the total (#243)`() {
        val spend = buildJsonObject {
            put("total", "€1,240")
            put("not_converted", "₹8,500")
        }
        val next = builder.toolResult(ToolOutcome.Done(ToolCall("get_total_spend"), spend), callsLeft = 2)
        assertTrue(next.contains("giving total and not_converted in words"))

        val noRate = buildJsonObject {
            put("unavailable", "no_rate")
            put("message", "Safe to spend can't be worked out yet.")
            put("not_converted", "₹1,15,600")
        }
        assertTrue(
            builder.toolResult(
                ToolOutcome.Done(ToolCall("get_safe_to_spend"), noRate),
                2,
            ).contains("giving not_converted"),
        )

        val compared = buildJsonObject { put("change", "€40 more (5%)") }
        assertFalse(builder.toolResult(ToolOutcome.Done(ToolCall("compare_periods"), compared), 2).contains("giving"))
        val leftOut = buildJsonObject {
            put("change", "€40 more (5%)")
            put("not_converted_a", "₹2,000")
        }
        assertTrue(
            builder.toolResult(ToolOutcome.Done(ToolCall("compare_periods"), leftOut), 2)
                .contains("giving change and not_converted_a in words"),
        )
    }

    @Test
    fun `the model reads category names, never ids (#171)`() {
        val spend = buildJsonObject {
            put("group_by", "category")
            putJsonArray("by_category") {
                addJsonObject {
                    put("name", "bills_utilities")
                    put("amount", "₹3,400")
                }
                addJsonObject {
                    put("name", "food_delivery")
                    put("amount", "₹1,200")
                }
            }
        }
        val next = builder.toolResult(ToolOutcome.Done(ToolCall("get_total_spend"), spend), callsLeft = 2)
        assertTrue(next.contains(""""name":"bills and utilities""""))
        assertTrue(next.contains(""""name":"food delivery""""))
        assertFalse(next.contains("bills_utilities"))
        assertTrue(next.contains(""""group_by":"category""""))
    }
}

package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The question's period in the call and its result, and the check before an answer is shown
 * (#270), on [DecemberLedger]: today is 19 December 2026 and the records start on 1 October.
 */
class QuestionPeriodTest {

    private val ledger = ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian)
    private val parser = PeriodParser(ledger.today)
    private val check = PeriodCheck(ledger)

    private fun call(json: String): ToolCall {
        val obj = Json.parseToJsonElement(json).jsonObject
        return ToolCall(obj.getValue("tool").jsonPrimitive.content, obj.getValue("args").jsonObject)
    }

    private fun ask(question: String, json: String, vararg earlier: String): ToolOutcome =
        ToolExecutor(ledger, period = parser.parse(question, earlier.toList())).execute(call(json))

    private fun ToolOutcome.result(): JsonObject {
        assertTrue("expected Done, got $this", this is ToolOutcome.Done)
        return json
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private val lastMonthCall = """{"tool": "get_total_spend", "args": {"range": "last_30_days", "view": "spent"}}"""

    @Test
    fun `the asked period replaces the range the model wrote, and the result says so`() {
        val outcome = ask("how much did I spend in the last 2 months", lastMonthCall)
        val result = outcome.result()
        assertEquals("""{"last":2,"unit":"month"}""", outcome.call.args.getValue("range").toString())
        assertEquals("20 Oct – 19 Dec", result.text("period"))
        assertEquals("last 2 months", result.text("asked"))
        // November's ₹2,000 groceries and December's ₹21,300.
        assertEquals("₹23,300", result.text("total"))
        assertFalse("records_from" in result)
    }

    @Test
    fun `a range that starts before the first record says where the records start`() {
        val result = ask("total spend last 6 months?", lastMonthCall).result()
        assertEquals("20 Jun – 19 Dec", result.text("period"))
        assertEquals("1 Oct", result.text("records_from"))
    }

    @Test
    fun `a range that ends before the first record has nothing to add up`() {
        val result = ask("how much did I spend in March?", lastMonthCall).result()
        assertEquals("before_records", result.text("unavailable"))
        assertEquals(
            "Your records start on 1 Oct, so there is nothing to look at for 1 Mar – 31 Mar.",
            result.text("message"),
        )
    }

    @Test
    fun `a comparison for one period and no comparison becomes a total over it`() {
        // The phone's "how much I spent in last 6 months" ran compare_periods(this_month, last_30_days).
        val outcome = ask(
            "how much I spent in last 2 months",
            """{"tool": "compare_periods", "args": """ +
                """{"range_a": "this_month", "range_b": "last_30_days", "view": "spent"}}""",
        )
        assertEquals(ToolSchemas.GET_TOTAL_SPEND, outcome.call.name)
        assertEquals("₹23,300", outcome.result().text("total"))
    }

    @Test
    fun `a comparison of the asked period with another is kept, and one of a period with itself is a total`() {
        // Comparison words this parser doesn't read ("se zyada"): the model's comparison stands.
        val kept = ask(
            "kya is month last month se zyada kharch hua",
            """{"tool": "compare_periods", "args": """ +
                """{"range_a": "this_month", "range_b": "last_month", "view": "spent"}}""",
        )
        assertEquals(ToolSchemas.COMPARE_PERIODS, kept.call.name)
        val itself = ask(
            "how much on transport last month",
            """{"tool": "compare_periods", "args": """ +
                """{"range_a": "last_month", "range_b": "last_month", "view": "spent"}}""",
        )
        assertEquals(ToolSchemas.GET_TOTAL_SPEND, itself.call.name)
    }

    @Test
    fun `a total for a question comparing two periods becomes a comparison`() {
        val outcome = ask(
            "november vs october groceries",
            """{"tool": "get_total_spend", "args": {"range": "last_month", "view": "spent"}}""",
        )
        assertEquals(ToolSchemas.COMPARE_PERIODS, outcome.call.name)
        val result = outcome.result()
        assertEquals("last_month", result.text("range_a"))
        assertEquals("1 Oct – 31 Oct", result.text("period_b"))
        assertEquals("₹2,000", result.text("total_a"))
        assertEquals("november vs october", result.text("asked"))
    }

    @Test
    fun `a comparison keeps the model's other period when the question names one`() {
        val outcome = ask(
            "is food this month more than usual",
            """{"tool": "compare_periods", "args": """ +
                """{"range_a": "this_month", "range_b": "last_90_days", "view": "spent"}}""",
        )
        assertEquals("this_month", outcome.call.args.getValue("range_a").jsonPrimitive.content)
        assertEquals("last_90_days", outcome.call.args.getValue("range_b").jsonPrimitive.content)
    }

    @Test
    fun `dues look ahead and keep their own range`() {
        val outcome =
            ask(
                "what is due in the last 2 months",
                """{"tool": "get_upcoming_dues", "args": {"range": "this_month"}}""",
            )
        assertEquals("this_month", outcome.call.args.getValue("range").jsonPrimitive.content)
    }

    @Test
    fun `a follow-up keeps the earlier period`() {
        val outcome = ask(
            "only groceries",
            """{"tool": "get_total_spend", "args": """ +
                """{"range": "this_month", "view": "spent", "filter": {"categories": ["groceries"]}}}""",
            "how much did i spend last month",
        )
        val result = outcome.result()
        assertEquals("last_month", outcome.call.args.getValue("range").jsonPrimitive.content)
        assertEquals("₹2,000", result.text("total"))
        assertEquals("""{"categories":["groceries"]}""", result.getValue("filter").toString())
    }

    @Test
    fun `a call that ran as the model wrote it gets its result as before`() {
        val result = ask(
            "what did I spend last month",
            """{"tool": "get_total_spend", "args": {"range": "last_month", "view": "spent"}}""",
        ).result()
        assertFalse("asked" in result)
        assertFalse("filter" in result)
    }

    @Test
    fun `the period's words are never a merchant`() {
        val outcome = ask(
            "what did i spend on christmas day",
            """{"tool": "list_transactions", "args": """ +
                """{"range": "yesterday", "filter": {"merchants": ["Christmas Day"]}}}""",
        )
        assertFalse("filter" in outcome.call.args)
    }

    // --- The check before an answer is shown. ---

    @Test
    fun `results for the asked period pass`() {
        val period = parser.parse("how much did I spend in the last 2 months")
        val runs = listOf(ToolExecutor(ledger, period = period).execute(call(lastMonthCall)))
        assertEquals(PeriodVerdict.Fine, check.check(period, runs, "You spent ₹23,300 in the last 2 months."))
    }

    @Test
    fun `results for another period are caught, with what they cover`() {
        val period = parser.parse("how much did I spend in the last 2 months")
        // Run without the period, as before #270: the last 30 days.
        val runs = listOf(ToolExecutor(ledger).execute(call(lastMonthCall)))
        assertEquals(
            PeriodVerdict.NotCovered("last 2 months (20 Oct – 19 Dec)", listOf("20 Nov – 19 Dec")),
            check.check(period, runs, "You spent ₹21,300 in the last 2 months."),
        )
    }

    @Test
    fun `months one after another within the asked period are a breakdown, not another period`() {
        val period = parser.parse("show my spending month by month for the last three months in a table")
        val call =
            call("""{"tool": "query_money", "args": {"range": {"last": 3, "unit": "month"}, "group_by": "month"}}""")
        val runs = listOf(ToolExecutor(ledger, period = period).execute(call))
        val months = runs.single().result().getValue("by_month").jsonArray.map { it.jsonObject.text("name") }
        // A table of each month, as the app writes it for a table request (#274).
        val table = months.joinToString("\n", prefix = "| Month | Amount |\n| --- | ---: |\n") { "| $it | ₹1 |" }
        // Not judged mislabelled (the figures check, which the placeholder amounts fail, is separate).
        assertTrue(check.check(period, runs, table) !is PeriodVerdict.Mislabelled)
        // One month alone, for the three, is still another period.
        assertTrue(check.check(period, runs, "You spent ₹1 in ${months.last()}.") is PeriodVerdict.Mislabelled)
    }

    @Test
    fun `an answer naming only another period is caught`() {
        val period = parser.parse("how much did I spend in the last 2 months")
        val runs = listOf(ToolExecutor(ledger, period = period).execute(call(lastMonthCall)))
        val verdict = check.check(period, runs, "You spent ₹23,300 in the last 30 days.")
        assertEquals(PeriodVerdict.Mislabelled("last 2 months (20 Oct – 19 Dec)", listOf("last 30 days")), verdict)
        // Dates the result wrote, and a covered period beside another, are fine.
        assertEquals(PeriodVerdict.Fine, check.check(period, runs, "₹23,300 from 20 Oct – 19 Dec."))
        assertEquals(
            PeriodVerdict.Fine,
            check.check(period, runs, "₹23,300 in the last 2 months; more than last month."),
        )
    }

    @Test
    fun `tools without a range, unavailable results and the snapshot's months pass`() {
        val sixMonths = parser.parse("how much did I spend in the last 6 months")
        val owed = ToolExecutor(ledger).execute(call("""{"tool": "get_owed", "args": {}}"""))
        assertEquals(PeriodVerdict.Fine, check.check(sixMonths, listOf(owed), "You owe ₹0."))
        val march = parser.parse("how much did I spend in March?")
        val before = ToolExecutor(ledger, period = march).execute(call(lastMonthCall))
        assertEquals(PeriodVerdict.Fine, check.check(march, listOf(before), "Your records start on 1 Oct."))
        assertEquals(PeriodVerdict.Fine, check.check(parser.parse("spent this month?"), emptyList(), "₹21,300."))
        assertEquals(
            PeriodVerdict.NotCovered("last 6 months (20 Jun – 19 Dec)", emptyList()),
            check.check(sixMonths, emptyList(), "₹21,300."),
        )
    }

    @Test
    fun `the first record's day comes from the results`() {
        val period = parser.parse("total spend last 6 months?")
        val runs = listOf(ToolExecutor(ledger, period = period).execute(call(lastMonthCall)))
        assertEquals("1 Oct", check.recordsFrom(runs))
    }
}

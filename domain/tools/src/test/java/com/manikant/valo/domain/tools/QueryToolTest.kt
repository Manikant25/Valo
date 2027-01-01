package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.TxnKind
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
 * `query_money` on [DecemberLedger] (today 19 December 2026). December's spends: groceries
 * ₹2,500 (Sat 5), EMI ₹8,500 and food ₹800 (Thu 10), hotel €100 = ₹9,000 (Sat 12), an app for
 * $10 with no rate (Sun 13), late fee ₹500 (Mon 14): ₹21,300 counted. November: groceries ₹2,000.
 * A salary of ₹1,00,000 on the 1st of each month; a failed ₹1,200 debit on 3 December.
 */
class QueryToolTest {

    private val ledger = ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian)

    private fun query(args: String): JsonObject {
        val call = ToolCall(ToolSchemas.QUERY_MONEY, Json.parseToJsonElement(args).jsonObject)
        val outcome = ToolExecutor(ledger).execute(call)
        assertTrue("expected Done, got $outcome", outcome is ToolOutcome.Done)
        return outcome.json
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.list(key: String): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

    @Test
    fun `a plain sum is the Spent view's total`() {
        val result = query("""{"range": "this_month"}""")
        assertEquals("₹21,300", result.text("value"))
        assertEquals("total", result.text("metric"))
        assertEquals("5", result.text("count"))
        assertEquals("$10", result.text("not_converted"))
        assertEquals("1 Dec – 19 Dec", result.text("period"))
    }

    @Test
    fun `an average per week divides by the range's weeks, and per transaction by the count`() {
        // ₹21,300 over 19 days, times 7.
        val week = query("""{"range": "this_month", "metric": "avg", "per": "week"}""")
        assertEquals("₹7,847.37", week.text("value"))
        assertEquals("average per week", week.text("metric"))
        assertEquals("₹21,300", week.text("total"))
        assertEquals("₹4,260", query("""{"range": "this_month", "metric": "avg"}""").text("value"))
        assertEquals("₹1,121.05", query("""{"range": "this_month", "metric": "avg", "per": "day"}""").text("value"))
    }

    @Test
    fun `single spends give the median, the biggest and the top rows`() {
        assertEquals("₹2,500", query("""{"range": "this_month", "metric": "median"}""").text("value"))
        assertEquals("₹9,000", query("""{"range": "this_month", "metric": "max"}""").text("value"))
        assertEquals("₹500", query("""{"range": "this_month", "metric": "min"}""").text("value"))
        // An even count: halfway between the middle two (₹2,500 and ₹8,500 without the fee), not the upper one.
        assertEquals(
            "₹5,500",
            query("""{"range": "this_month", "metric": "median", "exclude": {"categories": ["fees_interest"]}}""")
                .text("value"),
        )
        val top = query("""{"range": "this_month", "sort": "largest", "limit": 2}""").list("rows")
        assertEquals(listOf("₹9,000", "₹8,500"), top.map { it.text("amount") })
        assertEquals("seaview", top.first().text("payee"))
    }

    @Test
    fun `include and exclude filters and amounts`() {
        assertEquals(
            "₹12,800",
            query("""{"range": "this_month", "exclude": {"categories": ["emi_loans"]}}""").text("value"),
        )
        val over = query("""{"range": "this_month", "amount_min": 1000}""")
        assertEquals("₹20,000", over.text("value"))
        assertEquals("3", over.text("count"))
        assertEquals(
            "1",
            query(
                """{"range": "this_month", "metric": "count", "amount_min": 1000, "amount_max": 5000}""",
            ).text("value"),
        )
        assertEquals(
            "₹2,500",
            query("""{"range": "this_month", "filter": {"categories": ["groceries"]}}""").text("value"),
        )
    }

    @Test
    fun `an exclusion says what it took out, nothing when the period has none of it`() {
        val noEmi = query("""{"range": "this_month", "exclude": {"categories": ["emi_loans"]}}""")
        assertEquals("₹8,500", noEmi.text("left_out"))
        val noRent = query("""{"range": "this_month", "exclude": {"categories": ["rent"]}}""")
        assertEquals("₹21,300", noRent.text("value"))
        assertEquals("₹0", noRent.text("left_out"))
        assertFalse("left_out" in query("""{"range": "this_month"}"""))
        val saved = query("""{"range": "this_month", "direction": "both", "exclude": {"categories": ["rent"]}}""")
        assertFalse("left_out" in saved)
    }

    @Test
    fun `money in, savings and kinds`() {
        val income = query("""{"range": "this_month", "direction": "in"}""")
        assertEquals("₹1,00,000", income.text("value"))
        assertEquals("in", income.text("direction"))
        val saved = query("""{"range": "this_month", "direction": "both"}""")
        assertEquals("₹1,00,000", saved.text("money_in"))
        assertEquals("₹21,300", saved.text("spent"))
        assertEquals("₹78,700", saved.text("net"))
        assertEquals("79%", saved.text("savings_rate"))
        assertFalse("money_in_note" in saved)
        // 10–14 December: ₹18,800 spent and no income seen. No meaningless rate; the reason in words.
        val thin = query("""{"range": {"from": "2026-12-10", "to": "2026-12-14"}, "direction": "both"}""")
        assertFalse("savings_rate" in thin)
        assertEquals(
            "Only ₹0 came in to the accounts Valo reads, so this may not be your real saving.",
            thin.text("money_in_note"),
        )
        assertEquals("₹1,200", query("""{"range": "this_month", "kind": "failed"}""").text("value"))
        assertEquals("₹8,500", query("""{"range": "this_month", "kind": "emi"}""").text("value"))
    }

    @Test
    fun `money invested and moved to other accounts answer by kind, and are never spending (#294)`() {
        val base = DecemberLedger.snapshot
        val extra = listOf(
            DecemberLedger.txn(
                "fund",
                "2026-12-06",
                DecemberLedger.account,
                TxnKind.INVESTMENT,
                DecemberLedger.rupees(5_000),
            ),
            DecemberLedger.txn(
                "self",
                "2026-12-07",
                DecemberLedger.account,
                TxnKind.INTERNAL_TRANSFER,
                DecemberLedger.rupees(20_000),
            ),
        )
        val ledger =
            ToolLedger(base.copy(transactions = base.transactions + extra), DecemberLedger.today, NumberingStyle.Indian)
        fun ask(args: String) = (
            ToolExecutor(ledger).execute(
                ToolCall(ToolSchemas.QUERY_MONEY, Json.parseToJsonElement(args).jsonObject),
            ) as ToolOutcome.Done
            ).json

        assertEquals("₹5,000", ask("""{"range": "this_month", "kind": "investment"}""").text("value"))
        assertEquals("₹20,000", ask("""{"range": "this_month", "kind": "transfer"}""").text("value"))
        assertEquals("₹21,300", ask("""{"range": "this_month"}""").text("value"))
    }

    @Test
    fun `months, weekdays and the share of spending`() {
        val months = query("""{"range": "last_90_days", "group_by": "month", "sort": "largest"}""")
        assertEquals(listOf("Dec 2026", "Nov 2026"), months.list("by_month").map { it.text("name") })
        // Without a sort, months come in time order and every one is the answer.
        val trend = query("""{"range": "last_90_days", "group_by": "month"}""")
        assertEquals(listOf("Nov 2026", "Dec 2026"), trend.list("by_month").map { it.text("name") })
        assertFalse("highest" in trend)
        assertEquals("Dec 2026: ₹21,300", months.text("highest"))
        // December is still running: the cheapest finished month is November.
        assertEquals("Nov 2026: ₹2,000", months.text("lowest"))
        val days = query("""{"range": "this_month", "group_by": "weekday"}""")
        assertEquals("₹11,500", days.text("weekends"))
        assertEquals("₹9,800", days.text("weekdays"))
        assertEquals("Monday", days.list("by_weekday").first().text("name"))
        assertEquals(
            "12%",
            query(
                """{"range": "this_month", "metric": "share", "filter": {"categories": ["groceries"]}}""",
            ).text("value"),
        )
    }

    @Test
    fun `usual for as many days, and the period before`() {
        // September to November (91 days) held November's ₹2,000; this month so far is 19 days, so
        // usual is ₹2,000 × 19 / 91, not a whole usual month against 19 days (#243 QA-01).
        val usual = query("""{"range": "this_month", "vs": "usual"}""")
        assertEquals("₹417.58", usual.text("usual"))
        assertEquals("19", usual.text("usual_days"))
        assertEquals("1 Sep – 30 Nov", usual.text("usual_from"))
        assertTrue(usual.text("vs_usual").endsWith("% more"))
        assertFalse("usual_month" in usual)
        val previous = query("""{"range": "this_month", "vs": "previous"}""")
        assertEquals("12 Nov – 30 Nov", previous.text("previous_period"))
        assertEquals("₹0", previous.text("previous_total"))
    }

    @Test
    fun `two of the question's terms side by side`() {
        val question = "groceries vs travel this month"
        val terms = TermResolver(CoreTerms.ALL).resolve(question, ledger)
        val intent = QuestionIntentParser("INR").parse(question, terms)
        assertEquals(QueryGroup.TERM, intent.groupBy)
        val call = ToolCall(
            ToolSchemas.GET_TOTAL_SPEND,
            Json.parseToJsonElement("""{"range": "this_month", "view": "spent"}""").jsonObject,
        )
        val outcome = ToolExecutor(ledger, terms, intent = intent).execute(call)
        val sides = outcome.json.list("by_term").associate { it.text("name") to it.text("amount") }
        assertEquals(mapOf("travel" to "₹9,000", "groceries" to "₹2,500"), sides)
    }

    @Test
    fun `a metric with nothing to read says none`() {
        val result = query("""{"range": "today", "metric": "max"}""")
        assertEquals("none", result.text("value"))
        assertFalse("rows" in result)
    }

    @Test
    fun `the biggest few groups, their share, and how often each instrument is used`() {
        // Travel ₹9,000 and EMI ₹8,500 of ₹21,300: 82%, where the share of everything said 100%.
        val share = query("""{"range": "this_month", "metric": "share", "group_by": "category", "limit": 2}""")
        assertEquals("82%", share.text("value"))
        assertEquals("₹21,300", share.text("of_total"))
        val top = query("""{"range": "this_month", "group_by": "category", "sort": "largest", "limit": 2}""")
        assertEquals(listOf("travel", "emi_loans"), top.list("by_category").map { it.text("name") })
        // The account paid twice this month (groceries, EMI), the card three times (food, hotel, fee).
        val least =
            query("""{"range": "this_month", "metric": "count", "group_by": "instrument", "sort": "smallest"}""")
        val used = least.list("by_instrument")
        assertEquals(listOf("2", "3"), used.map { it.text("count") })
        assertTrue(least.text("least").contains("2 payments"))
        assertFalse("top" in least)
    }
}

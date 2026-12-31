package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.BalanceAnchor
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tools on [DecemberLedger]; expected numbers are worked out in the comments. */
class ToolExecutorTest {

    private val today = DecemberLedger.today
    private val transactions = DecemberLedger.transactions
    private val snapshot = DecemberLedger.snapshot
    private val card = DecemberLedger.card

    private val executor = ToolExecutor(ToolLedger(snapshot, today, NumberingStyle.Indian))

    private fun run(json: String): JsonObject {
        val obj = Json.parseToJsonElement(json).jsonObject
        val outcome = executor.execute(
            ToolCall(obj.getValue("tool").jsonPrimitive.content, obj.getValue("args").jsonObject),
        )
        assertTrue("expected Done, got $outcome", outcome is ToolOutcome.Done)
        return outcome.json
    }

    /** `get_total_spend` for this month with the other [args]. */
    private fun thisMonth(args: String): JsonObject =
        run("""{"tool": "get_total_spend", "args": {"range": "this_month", $args}}""")

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.list(key: String): List<JsonObject> = getValue(key).jsonArray.map { it.jsonObject }

    @Test
    fun `this month's spending by category, with the dollar purchase left out`() {
        val result = thisMonth(""""view": "spent", "group_by": "category"""")
        // 2,500 groceries + 8,500 EMI + 800 food + 9,000 hotel + 500 fee = 21,300. The bill payment
        // and the failed debit don't count.
        assertEquals("INR", result.text("currency"))
        assertEquals("1 Dec – 19 Dec", result.text("period"))
        assertEquals("₹21,300", result.text("total"))
        assertEquals("5", result.text("transaction_count"))
        assertEquals("$10", result.text("not_converted"))
        // The dollar purchase has no rate: it stands in as an average spend (₹4,260), not accounted for.
        assertEquals("83", result.text("coverage_pct"))
        val categories = result.list("by_category").map { it.text("name") to it.text("amount") }
        assertEquals("travel" to "₹9,000", categories.first())
        assertEquals(5, categories.size)
    }

    @Test
    fun `merchant and channel breakdowns use the names the user knows`() {
        val merchants = run(
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", "group_by": "merchant"}}""",
        )
            .list("by_merchant").map { it.text("name") to it.text("amount") }
        assertEquals("seaview" to "₹9,000", merchants.first())
        val channels = run(
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", "group_by": "channel"}}""",
        )
            .list("by_channel").associate { it.text("name") to it.text("amount") }
        // Card: 800 + 9,000 + 500; account: 2,500 + 8,500.
        assertEquals(mapOf("credit_card" to "₹10,300", "account" to "₹11,000"), channels)
    }

    @Test
    fun `a filtered total has no coverage line`() {
        val result = run(
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent",
               "filter": {"merchants": ["Fresh Mart"]}}}""",
        )
        assertEquals("₹2,500", result.text("total"))
        assertFalse("coverage_pct" in result)
    }

    @Test
    fun `categories and merchants match either, and the other keys narrow them`() {
        val either = thisMonth(
            """"view": "spent", "filter": {"categories": ["food_delivery"], "merchants": ["Fresh Mart"]}""",
        )
        // 800 food + 2,500 at Fresh Mart.
        assertEquals("₹3,300", either.text("total"))
        val onCard = thisMonth(
            """"view": "spent", "filter": {"categories": ["food_delivery"], "merchants": ["Fresh Mart"],
               "channels": ["credit_card"]}""",
        )
        // Fresh Mart was paid from the account.
        assertEquals("₹800", onCard.text("total"))
    }

    @Test
    fun `cash flow counts the card bill payment and not the card purchases`() {
        val result = run("""{"tool": "get_total_spend", "args": {"range": "this_month", "view": "cash_flow"}}""")
        // In: 1,00,000 salary. Out: 2,500 + 15,000 bill + 8,500 EMI = 26,000.
        assertEquals("₹1,00,000", result.text("money_in"))
        assertEquals("₹26,000", result.text("money_out"))
        assertEquals("₹74,000", result.text("net"))
    }

    @Test
    fun `comparing two months gives both totals and the change`() {
        val result = run(
            """{"tool": "compare_periods", "args": {"range_a": "this_month", "range_b": "last_month", "view": "spent",
               "filter": {"categories": ["groceries"]}}}""",
        )
        assertEquals("₹2,500", result.text("total_a"))
        assertEquals("₹2,000", result.text("total_b"))
        assertEquals("₹500 more (25%)", result.text("change"))
        assertEquals("19", result.text("days_a"))
    }

    @Test
    fun `invalid arguments run nothing and come back as a structured error`() {
        val outcome = executor.execute(
            ToolCall("get_total_spend", Json.parseToJsonElement("""{"range": "december"}""").jsonObject),
        )
        assertTrue(outcome is ToolOutcome.Rejected)
        assertEquals("invalid_arguments", outcome.json.text("error"))
    }

    @Test
    fun `the balance change starts with the card bill payment, named by the card it paid`() {
        val result = run("""{"tool": "explain_balance_change", "args": {"range": "this_month"}}""")
        val largest = result.list("largest").first()
        assertEquals("card_bill_payment", largest.text("kind"))
        assertEquals("₹15,000", largest.text("amount"))
        assertEquals("Card ••9876", largest.text("to"))
        assertEquals("8 Dec", largest.text("date"))
    }

    @Test
    fun `safe to spend runs to the next payday`() {
        val result = run("""{"tool": "get_safe_to_spend", "args": {}}""")
        assertEquals("1 Jan 2027", result.text("payday"))
        assertEquals("13", result.text("days_left"))
        assertTrue(result.text("per_day").startsWith("₹"))
    }

    @Test
    fun `affordability converts a foreign price and spreads what is left`() {
        val result = run("""{"tool": "check_affordability", "args": {"amount": 100, "currency": "EUR"}}""")
        assertEquals("€100", result.text("price"))
        assertEquals("₹9,000", result.text("price_in_home_currency"))
        assertEquals("true", result.text("affordable"))
        val noRate = run("""{"tool": "check_affordability", "args": {"amount": 100, "currency": "GBP"}}""")
        assertEquals("no_rate", noRate.text("unavailable"))
    }

    @Test
    fun `since payday has no dates without a payday`() {
        val noSalary = snapshot.copy(transactions = transactions.filter { !it.id.startsWith("salary") })
        val outcome = ToolExecutor(ToolLedger(noSalary, today, NumberingStyle.Indian)).execute(
            ToolCall(
                "get_total_spend",
                Json.parseToJsonElement("""{"range": "since_payday", "view": "spent"}""").jsonObject,
            ),
        )
        assertEquals("no_payday", outcome.json.text("unavailable"))
    }

    @Test
    fun `transactions are listed newest first, up to the limit`() {
        val result = run("""{"tool": "list_transactions", "args": {"range": "this_month", "limit": 2}}""")
        assertEquals("2", result.text("shown"))
        assertEquals("10", result.text("matching"))
        val first = result.list("rows").first()
        assertEquals("14 Dec", first.text("date"))
        assertEquals("−₹500", first.text("amount"))
        assertEquals("fee", first.text("kind"))
    }

    @Test
    fun `the card's bill is paid and the late fee counts as an avoidable cost`() {
        val owed = run("""{"tool": "get_owed", "args": {}}""").list("accounts").single()
        assertEquals("Card ••9876", owed.text("name"))
        // Paid: said in a word, with no "₹0 unpaid" and no due date to misread as still due.
        assertEquals("true", owed.text("bill_paid"))
        assertNull(owed["bill_unpaid"])
        assertNull(owed["bill_due_date"])
        val costs = run("""{"tool": "get_avoidable_costs", "args": {"range": "this_month"}}""")
        assertTrue(costs.text("total").startsWith("₹"))
    }

    @Test
    fun `a total filtered to one foreign currency says so, with what was spent in it`() {
        val result = thisMonth(""""view": "spent", "filter": {"currencies": ["USD"]}""")
        assertEquals("USD", result.text("spent_in"))
        assertTrue(result.text("total_in_currency"), result.text("total_in_currency").startsWith("$"))
        assertNull(thisMonth(""""view": "spent"""")["spent_in"])
        assertNull(thisMonth(""""view": "cash_flow", "filter": {"currencies": ["USD"]}""")["spent_in"])
    }

    @Test
    fun `costs lead with the type the question names, in words`() {
        val call = ToolCall("get_avoidable_costs", Json.parseToJsonElement("""{"range": "this_month"}""").jsonObject)
        val asked = ToolExecutor(
            ToolLedger(snapshot, today, NumberingStyle.Indian),
            terms = QuestionTerms("What did late fees cost me this month?", emptyList()),
        ).execute(call) as ToolOutcome.Done
        assertEquals("late fee", asked.json.text("asked_type"))
        assertTrue(asked.json.text("asked_total").startsWith("₹"))
        val plain = run("""{"tool": "get_avoidable_costs", "args": {"range": "this_month"}}""")
        assertNull(plain["asked_total"])
        assertTrue(plain.list("by_type").none { "_" in it.text("type") })
    }

    @Test
    fun `a card in credit says so in words, not with a minus sign`() {
        // An overpaid bill: ₹16,000 paid against the ₹15,000 bill and nothing charged since leaves ₹1,000 in credit.
        val overpaid = snapshot.copy(
            transactions = transactions.filter { it.instrumentId != "card" } + listOf(
                DecemberLedger.txn(
                    "over",
                    "2026-12-08",
                    card,
                    TxnKind.CARD_BILL_PAYMENT,
                    DecemberLedger.rupees(1_000),
                    direction = Direction.CREDIT,
                ),
            ),
            links = emptyList(),
        )
        // The statement said nothing was owed at the start of the month, so the credit is real.
        val statement = BalanceAnchor("card", LocalDate(2026, 12, 1), DecemberLedger.rupees(0))
        val result = ToolExecutor(ToolLedger(overpaid, today, NumberingStyle.Indian, owedAnchors = listOf(statement)))
            .execute(ToolCall("get_owed")).json
        assertEquals("₹0", result.text("total_owed"))
        assertEquals("₹1,000", result.text("total_credit_balance"))
        val owed = result.list("accounts").single()
        assertEquals("₹0", owed.text("owed"))
        assertEquals("₹1,000", owed.text("credit_balance"))
        assertNull(owed["estimated"])
    }

    @Test
    fun `a card with no statement that comes out in credit owes an amount not known yet`() {
        // The December ledger has no statement for the card: its ₹15,000 bill payment settles spending
        // from before the ledger began, more than the ₹10,300 captured since, so it isn't a credit.
        val result = run("""{"tool": "get_owed", "args": {}}""")
        assertEquals("₹0", result.text("total_owed"))
        assertNull(result["total_credit_balance"])
        assertEquals("1", result.text("accounts_not_known"))
        val owed = result.list("accounts").single()
        assertEquals(OWED_NOT_KNOWN, owed.text("owed"))
        assertNull(owed["credit_balance"])
        assertNull("not known is not an estimate", owed["estimated"])
    }

    @Test
    fun `a card with no statement that still owes something is an estimate`() {
        val owing = snapshot.copy(
            transactions = transactions.filter { it.id != "bill-card" },
            links = emptyList(),
        )
        val result = ToolExecutor(ToolLedger(owing, today, NumberingStyle.Indian)).execute(ToolCall("get_owed")).json
        assertNull(result["accounts_not_known"])
        val owed = result.list("accounts").single()
        assertEquals(result.text("total_owed"), owed.text("owed"))
        assertEquals("true", owed.text("estimated"))
    }

    @Test
    fun `dues for this month run to the end of the month`() {
        assertEquals(
            "1 Dec – 31 Dec",
            run("""{"tool": "get_upcoming_dues", "args": {"range": "this_month"}}""").text("period"),
        )
    }

    @Test
    fun `a recurring due is labelled with the payee's resolved name`() {
        val bills = listOf("2026-09-12", "2026-10-12", "2026-11-12").mapIndexed { i, day ->
            DecemberLedger.txn(
                "power-$i",
                day,
                DecemberLedger.account,
                TxnKind.PURCHASE,
                DecemberLedger.rupees(1_400),
                "bills_utilities",
                merchant = "k-citypowerboard",
                counterparty = "citypowerboard@kestrel",
            )
        }
        val ledger = ToolLedger(
            snapshot.copy(transactions = snapshot.transactions + bills),
            today,
            NumberingStyle.Indian,
            names = mapOf("k-citypowerboard" to "City Power Board"),
        )
        val dues = ToolExecutor(ledger).execute(
            ToolCall(
                "get_upcoming_dues",
                Json.parseToJsonElement(
                    """{"range": "this_month"}""",
                ).jsonObject,
            ),
        ).json.list("dues")
        assertTrue(dues.toString(), dues.any { it.text("label") == "City Power Board" })
        assertTrue(dues.none { it.text("label") == "Citypowerboard" })
    }

    @Test
    fun `goal tools say goals aren't set up instead of guessing`() {
        assertEquals("no_goals", run("""{"tool": "get_goal_status", "args": {}}""").text("unavailable"))
    }

    @Test
    fun `a cut saves a third of 90 days' spending times the percent, rounded down`() {
        val result =
            run("""{"tool": "simulate_cut", "args": {"filter": {"categories": ["groceries"]}, "percent": 10}}""")
        // 2,000 + 2,500 in the last 90 days = 4,500; 10% over three months = 150.
        assertEquals("₹4,500", result.text("spent_in_90_days"))
        assertEquals("₹150", result.text("monthly_saving"))
    }

    @Test
    fun `cancelling one regular payment saves its price, a month and a year`() {
        val streamly = listOf("2026-08-11", "2026-09-11", "2026-10-11", "2026-11-11", "2026-12-11").map {
            val price = DecemberLedger.rupees(499)
            DecemberLedger.txn("streamly-$it", it, card, TxnKind.PURCHASE, price, "subscriptions", "streamly")
        }
        val ledger = ToolLedger(snapshot.copy(transactions = transactions + streamly), today, NumberingStyle.Indian)
        val call = ToolCall(
            "simulate_cut",
            Json.parseToJsonElement("""{"filter": {"merchants": ["streamly"]}, "percent": 100}""").jsonObject,
        )
        val result = (ToolExecutor(ledger).execute(call) as ToolOutcome.Done).json
        assertEquals("₹499", result.text("price"))
        assertEquals("month", result.text("every"))
        assertEquals("₹499", result.text("saving_per_month"))
        assertEquals("₹5,988", result.text("saving_per_year"))
        // A cut of a category isn't one payment: no price.
        val groceries = """{"tool": "simulate_cut", "args": {"filter": {"categories": ["groceries"]}, "percent": 10}}"""
        assertFalse("price" in run(groceries))
    }
}

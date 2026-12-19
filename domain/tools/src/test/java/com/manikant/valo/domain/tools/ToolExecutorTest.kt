package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateTable
import com.manikant.valo.domain.engines.LedgerSnapshot
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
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
 * A small rupee ledger on Saturday 19 December 2026: salary on the 1st of three months, groceries,
 * food, an EMI, a card bill payment, a failed payment, a late fee, a euro hotel (rate ₹90) and a
 * dollar purchase with no rate. Expected numbers are worked out in the comments.
 */
class ToolExecutorTest {

    private val zone = TimeZone.of("Asia/Kolkata")
    private val inr = Currency.INR
    private val today = LocalDate(2026, 12, 19)

    private val account = instrument("acct", InstrumentType.BANK_ACCOUNT, "Savings ••1234")
    private val card = instrument("card", InstrumentType.CREDIT_CARD, "Card ••9876", statementDay = 18)

    private val transactions = listOf(
        salary("2026-10-01"),
        salary("2026-11-01"),
        salary("2026-12-01").copy(balanceAfter = rupees(1_20_000)),
        txn("groceries-nov", "2026-11-05", account, TxnKind.PURCHASE, rupees(2_000), "groceries", "freshmart"),
        txn("failed", "2026-12-03", account, TxnKind.FAILED, rupees(1_200), counterparty = "GADGETSTORE"),
        txn("groceries", "2026-12-05", account, TxnKind.PURCHASE, rupees(2_500), "groceries", "freshmart"),
        txn("bill", "2026-12-08", account, TxnKind.CARD_BILL_PAYMENT, rupees(15_000)),
        txn("bill-card", "2026-12-08", card, TxnKind.CARD_BILL_PAYMENT, rupees(15_000), direction = Direction.CREDIT),
        txn("emi", "2026-12-10", account, TxnKind.EMI, rupees(8_500), "emi_loans", "phonefin"),
        txn("food", "2026-12-10", card, TxnKind.PURCHASE, rupees(800), "food_delivery", "quickbite"),
        // €100 × 90 = ₹9,000.
        txn("hotel", "2026-12-12", card, TxnKind.PURCHASE, Money(100_00, Currency.EUR), "travel", "seaview"),
        // No dollar rate: left out of every total.
        txn("app", "2026-12-13", card, TxnKind.PURCHASE, Money(10_00, Currency.USD), "shopping", "appstore"),
        txn("late-fee", "2026-12-14", card, TxnKind.FEE, rupees(500), "fees_interest"),
    )

    private val snapshot = LedgerSnapshot(
        instruments = listOf(account, card),
        transactions = transactions,
        links = listOf(TxnLink("bill", "bill-card", LinkType.TRANSFER_PAIR)),
        cycles = listOf(
            CardCycle(
                "card",
                LocalDate(2026, 11, 18),
                LocalDate(2026, 12, 8),
                rupees(15_000),
                rupees(750),
                rupees(15_000),
            ),
        ),
        homeCurrency = inr,
        zone = zone,
        // Rates older than a week aren't used, so there's one for the hotel's day and one for today.
        rates = FxRateTable(listOf(12, 19).map { FxRate.parse(Currency.EUR, inr, LocalDate(2026, 12, it), "90") }),
    )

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
        assertEquals("1", result.text("not_converted"))
        assertEquals("100", result.text("coverage_pct"))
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
        assertEquals("false", owed.text("bill_overdue"))
        val costs = run("""{"tool": "get_avoidable_costs", "args": {"range": "this_month"}}""")
        assertTrue(costs.text("total").startsWith("₹"))
    }

    @Test
    fun `a card in credit says so in words, not with a minus sign`() {
        // An overpaid bill: ₹16,000 paid against the ₹15,000 bill and nothing charged since leaves ₹1,000 in credit.
        val overpaid = snapshot.copy(
            transactions = transactions.filter { it.instrumentId != "card" } + listOf(
                txn("over", "2026-12-08", card, TxnKind.CARD_BILL_PAYMENT, rupees(1_000), direction = Direction.CREDIT),
            ),
            links = emptyList(),
        )
        val result = ToolExecutor(ToolLedger(overpaid, today, NumberingStyle.Indian)).execute(ToolCall("get_owed")).json
        assertEquals("₹0", result.text("total_owed"))
        assertEquals("₹1,000", result.text("total_credit_balance"))
        val owed = result.list("accounts").single()
        assertEquals("₹0", owed.text("owed"))
        assertEquals("₹1,000", owed.text("credit_balance"))
    }

    @Test
    fun `dues for this month run to the end of the month`() {
        assertEquals(
            "1 Dec – 31 Dec",
            run("""{"tool": "get_upcoming_dues", "args": {"range": "this_month"}}""").text("period"),
        )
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

    private fun rupees(amount: Long) = Money.ofMajor(amount, inr)

    private fun salary(on: String) =
        txn("salary-$on", on, account, TxnKind.INCOME, rupees(1_00_000), counterparty = "ACME PAYROLL")

    private fun instrument(id: String, type: InstrumentType, label: String, statementDay: Int? = null) = Instrument(
        id = id,
        type = type,
        issuer = null,
        last4 = null,
        label = label,
        fundedBy = null,
        statementDay = statementDay,
        dueDay = null,
        confirmedByUser = true,
    )

    @Suppress("LongParameterList")
    private fun txn(
        id: String,
        on: String,
        instrument: Instrument,
        kind: TxnKind,
        amount: Money,
        category: String? = null,
        merchant: String? = null,
        counterparty: String? = null,
        direction: Direction = if (kind == TxnKind.INCOME) Direction.CREDIT else Direction.DEBIT,
    ) = Transaction(
        id = id,
        instrumentId = instrument.id,
        kind = kind,
        amount = amount,
        direction = direction,
        occurredAt = LocalDateTime.parse("${on}T12:00:00").toInstant(zone),
        merchantId = merchant,
        counterparty = counterparty,
        categoryId = category,
        refNo = null,
        balanceAfter = null,
        confidence = 1f,
        note = null,
    )
}

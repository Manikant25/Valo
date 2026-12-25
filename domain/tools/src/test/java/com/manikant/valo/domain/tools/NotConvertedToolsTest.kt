package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.fx.FxRateSource
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #243 QA-06 in chat: [DecemberLedger] read with a euro home currency and no rates. Only the €100
 * hotel converts; the rupee spends (₹2,500 + ₹8,500 + ₹800 + ₹500 = ₹12,300) and the $10 app
 * stay in their own currency. No result may read as if they weren't there.
 */
class NotConvertedToolsTest {

    private val euroHome = DecemberLedger.snapshot.copy(homeCurrency = Currency.EUR, rates = FxRateSource.NONE)
    private val ledger = ToolLedger(euroHome, DecemberLedger.today, NumberingStyle.Indian)

    private fun run(name: String, vararg args: Pair<String, String>): JsonObject {
        val call = ToolCall(name, JsonObject(args.toMap().mapValues { JsonPrimitive(it.value) }))
        return (ToolExecutor(ledger).execute(call) as ToolOutcome.Done).json
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    @Test
    fun `a total says what it couldn't convert, in its own currencies`() {
        val result = run("get_total_spend", "range" to "this_month", "view" to "spent")
        assertEquals("EUR", result.text("currency"))
        assertEquals("€100", result.text("total"))
        assertEquals("₹12,300, $10", result.text("not_converted"))
        // 1 converted spend of €100; each of the 5 without a rate weighs €100: 100 ÷ 600.
        assertEquals("16", result.text("coverage_pct"))
    }

    @Test
    fun `cash flow says what came in and went out without a rate`() {
        val result = run("get_total_spend", "range" to "this_month", "view" to "cash_flow")
        assertEquals("₹1,00,000", result.text("not_converted_in"))
        // Groceries, the EMI and the card bill paid from the account: ₹2,500 + ₹8,500 + ₹15,000.
        assertEquals("₹26,000", result.text("not_converted_out"))
    }

    @Test
    fun `a comparison says what each period left out`() {
        val result = run("compare_periods", "range_a" to "this_month", "range_b" to "last_month", "view" to "spent")
        assertEquals("₹12,300, $10", result.text("not_converted_a"))
        assertEquals("₹2,000", result.text("not_converted_b"))
    }

    @Test
    fun `safe to spend and affordability have no number, but say what has no rate`() {
        val safe = run("get_safe_to_spend")
        assertEquals("no_rate", safe.text("unavailable"))
        assertNull(safe["per_day"])
        assertTrue(safe.text("not_converted").startsWith("₹"))
        assertTrue(safe.text("message").contains("Daily exchange rates in Settings"))

        val call = ToolCall("check_affordability", JsonObject(mapOf("amount" to JsonPrimitive(500))))
        val afford = (ToolExecutor(ledger).execute(call) as ToolOutcome.Done).json
        assertEquals("no_rate", afford.text("unavailable"))
        assertNull(afford["affordable"])
    }

    @Test
    fun `owed and unexplained outflows list the amounts with no rate`() {
        val owed = run("get_owed")
        assertTrue(owed.text("not_converted").contains("₹"))
        val card = owed.getValue("accounts").jsonArray.single().jsonObject
        assertTrue(card.text("not_converted").contains("$10"))
        // The €100 hotel converts as it is; the rest is said in its own currencies beside it.
        assertEquals("€100", card.text("owed"))

        val outflows = run("get_unexplained_outflows", "range" to "this_month")
        assertEquals("16", outflows.text("coverage_pct"))
        assertEquals("₹12,300, $10", outflows.text("not_converted"))
    }

    @Test
    fun `the snapshot says what it left out and never reads 100 percent`() {
        val text = MoneySnapshot(ledger).text()
        assertTrue(
            text,
            text.startsWith("Spent this_month (1 Dec – 19 Dec): €100 in 1 transaction; no rate: ₹12,300, $10"),
        )
        assertTrue(text, "Safe to spend: unknown, some balances or bills have no exchange rate" in text)
        assertTrue(text, "Coverage this_month: 16% of spending accounted for" in text)
        assertFalse(text, "100%" in text)
    }

    @Test
    fun `a rupee home with every rate says nothing about rates`() {
        val home = ToolLedger(
            DecemberLedger.snapshot.copy(transactions = DecemberLedger.transactions.filter { it.id != "app" }),
            DecemberLedger.today,
            NumberingStyle.Indian,
        )
        val args = mapOf("range" to JsonPrimitive("this_month"), "view" to JsonPrimitive("spent"))
        val call = ToolCall("get_total_spend", JsonObject(args))
        val result = (ToolExecutor(home).execute(call) as ToolOutcome.Done).json
        assertNull(result["not_converted"])
        assertFalse("no rate" in MoneySnapshot(home).text())
    }
}

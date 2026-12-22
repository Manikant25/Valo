package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.engines.LedgerSnapshot
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The money snapshot on [DecemberLedger]; the numbers are the ones `ToolExecutorTest` works out. */
class MoneySnapshotTest {

    private val today = DecemberLedger.today

    private fun ledger(snapshot: LedgerSnapshot = DecemberLedger.snapshot) =
        ToolLedger(snapshot, today, NumberingStyle.Indian)

    private fun snapshotText(snapshot: LedgerSnapshot = DecemberLedger.snapshot) =
        MoneySnapshot(ledger(snapshot)).text()

    private fun tool(name: String, args: Map<String, String> = emptyMap()): JsonObject {
        val call = ToolCall(name, JsonObject(args.mapValues { JsonPrimitive(it.value) }))
        return (ToolExecutor(ledger()).execute(call) as ToolOutcome.Done).json
    }

    @Test
    fun `the snapshot of the December ledger`() {
        assertEquals(
            """
            Spent this_month (1 Dec – 19 Dec): ₹21,300 in 5 transactions; 1 not_converted
            Top categories this_month: travel ₹9,000, emi_loans ₹8,500, groceries ₹2,500
            Spent last_month (1 Nov – 30 Nov): ₹2,000 in 1 transaction
            Owed on cards: ₹0, credit_balance ₹4,700 (estimated)
            Dues still open this_month: none
            Safe to spend: ₹7,138 a day, ₹92,800 until payday 1 Jan 2027 (13 days)
            Coverage this_month: 100% of spending accounted for
            Account ids: acct = Savings ••1234, card = Card ••9876
            """.trimIndent(),
            snapshotText(),
        )
    }

    @Test
    fun `amounts read exactly as the tools say them`() {
        val text = snapshotText()
        val spent = tool("get_total_spend", mapOf("range" to "this_month", "view" to "spent"))
        val safe = tool("get_safe_to_spend")
        val owed = tool("get_owed")
        listOf(
            spent.getValue("total"),
            safe.getValue("per_day"),
            safe.getValue("available_until_payday"),
            owed.getValue("total_owed"),
            owed.getValue("total_credit_balance"),
        ).forEach { value ->
            val display = value.jsonPrimitive.content
            assertTrue("$display is not in the snapshot", display in text)
        }
    }

    @Test
    fun `an open card bill this month is listed with its date`() {
        val bill = CardCycle(
            "card",
            LocalDate(2026, 12, 8),
            LocalDate(2026, 12, 28),
            DecemberLedger.rupees(10_300),
            DecemberLedger.rupees(500),
            DecemberLedger.rupees(0),
        )
        val withBill = DecemberLedger.snapshot.copy(cycles = DecemberLedger.snapshot.cycles + bill)
        val dues = snapshotText(withBill).lines().single { it.startsWith("Dues") }
        assertTrue(dues, dues.startsWith("Dues still open this_month: 1, ₹10,300 in all: "))
        assertTrue(dues, dues.endsWith("₹10,300 on 28 Dec"))
    }

    @Test
    fun `without a payday, safe to spend says why instead of a number`() {
        val noSalary = DecemberLedger.snapshot.copy(
            transactions = DecemberLedger.transactions.filter { !it.id.startsWith("salary") },
        )
        val text = snapshotText(noSalary)
        assertTrue(text, "Safe to spend: unknown, no regular payday found yet" in text)
    }

    @Test
    fun `an empty ledger still gives a short snapshot with no categories`() {
        val empty = DecemberLedger.snapshot.copy(transactions = emptyList(), cycles = emptyList())
        val text = snapshotText(empty)
        assertTrue(text, text.startsWith("Spent this_month (1 Dec – 19 Dec): ₹0 in 0 transactions"))
        assertFalse(text, "Top categories" in text)
    }

    @Test
    fun `a long account name is cut before its digits, which tell the cards apart`() {
        val card = DecemberLedger.instrument("kc", InstrumentType.CREDIT_CARD, "Kestrel Bank Credit Card ••8148")
        val text = snapshotText(DecemberLedger.snapshot.copy(instruments = listOf(card)))
        assertTrue(text, "kc = Kestrel Bank… ••8148" in text)
    }

    @Test
    fun `many accounts and long names stay within about 150 tokens`() {
        val many = (1..20).map {
            DecemberLedger.instrument(
                "bank-$it",
                InstrumentType.BANK_ACCOUNT,
                "A very long account label number $it that goes on",
            )
        }
        val text = snapshotText(DecemberLedger.snapshot.copy(instruments = DecemberLedger.snapshot.instruments + many))
        assertTrue(text, text.lines().single { it.startsWith("Account ids") }.endsWith(", 16 more"))
        // About 3.2 characters a token (the assistant's estimate): 200 tokens is 640 characters.
        assertTrue("${text.length} characters", text.length <= MAX_CHARS)
    }

    private companion object {
        const val MAX_CHARS = 640
    }
}

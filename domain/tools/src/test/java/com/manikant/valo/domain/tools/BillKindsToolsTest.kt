package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Merchant
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.merchant.BillKinds
import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kinds of bill (#270): "electricity" is the user's electricity payees, or a plain "none found". */
class BillKindsToolsTest {

    private val account = DecemberLedger.account
    private val bills = Categories.BILLS_UTILITIES

    private val power = listOf("2026-11-11" to 1_200L, "2026-12-11" to 900L).map { (on, amount) ->
        DecemberLedger.txn(
            "power-$on",
            on,
            account,
            TxnKind.PURCHASE,
            DecemberLedger.rupees(amount),
            bills,
            "citypower",
        )
    }
    private val phone = DecemberLedger.txn(
        "phone",
        "2026-12-15",
        account,
        TxnKind.PURCHASE,
        DecemberLedger.rupees(349),
        bills,
        "mobitel",
    )
    private val airtel =
        DecemberLedger.txn(
            "airtel",
            "2026-12-02",
            account,
            TxnKind.PURCHASE,
            DecemberLedger.rupees(599),
            bills,
            "airtel",
        )

    private val names = mapOf("citypower" to "City Power Board", "mobitel" to "MobiTel Recharge", "airtel" to "Airtel")

    /** Airtel is a pack's biller whose name says no kind. */
    private val seeds = listOf(Merchant("airtel", "Airtel", emptyList(), bills, BillKinds.PHONE))

    private fun ledger(vararg extra: Transaction) = AssistantLedger.toolLedger(
        snapshot = DecemberLedger.snapshot.copy(transactions = DecemberLedger.transactions + extra),
        today = DecemberLedger.today,
        style = NumberingStyle.Indian,
        payeeNames = names,
        merchantSeeds = seeds,
    )

    private fun run(ledger: ToolLedger, question: String, json: String): ToolOutcome {
        val terms = TermResolver(CoreTerms.ALL).resolve(question, ledger)
        val obj = Json.parseToJsonElement(json).jsonObject
        return ToolExecutor(ledger, terms).execute(
            ToolCall(obj.getValue("tool").jsonPrimitive.content, obj.getValue("args").jsonObject),
        )
    }

    @Test
    fun `each bill payee's kind comes from the pack, else from its name, and other payees have none`() {
        val kinds = ledger(*(power + phone + airtel).toTypedArray()).billKinds
        assertEquals(
            mapOf("citypower" to BillKinds.ELECTRICITY, "mobitel" to BillKinds.PHONE, "airtel" to BillKinds.PHONE),
            kinds,
        )
    }

    @Test
    fun `electricity is the electricity payees, not every bill`() {
        val outcome = run(
            ledger(*(power + phone).toTypedArray()),
            "how much did i spend on electricity this month",
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent",
               "filter": {"categories": ["bills_utilities"]}}}""",
        )
        // Only City Power Board's ₹900 this month; the ₹349 recharge is a phone bill.
        assertEquals("₹900", outcome.json.getValue("total").jsonPrimitive.content)
        val filter = outcome.call.args.getValue("filter").jsonObject
        assertEquals(
            listOf("City Power Board"),
            filter.getValue("merchants").jsonArray.map {
                it.jsonPrimitive.content
            },
        )
        assertFalse("categories" in filter)
    }

    @Test
    fun `a kind of bill with no payee says none was found, instead of other bills`() {
        val outcome = run(
            ledger(phone, airtel),
            "when did i last pay the electricity bill",
            """{"tool": "list_transactions", "args": {"range": "this_month",
               "filter": {"categories": ["bills_utilities"]}, "limit": 1}}""",
        )
        assertEquals("none_of_kind", outcome.json.getValue("unavailable").jsonPrimitive.content)
        assertEquals(
            "I couldn't find any electricity bills in your records.",
            outcome.json.getValue("message").jsonPrimitive.content,
        )
        assertFalse("rows" in outcome.json)
    }

    @Test
    fun `a missing kind next to another term adds nothing and doesn't stop the answer`() {
        val outcome = run(
            ledger(phone),
            "how much did i spend on electricity and groceries this month",
            """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}""",
        )
        assertFalse("unavailable" in outcome.json)
        // Groceries only: ₹2,500; no bill is counted for the missing electricity.
        assertEquals("₹2,500", outcome.json.getValue("total").jsonPrimitive.content)
        assertTrue(outcome.call.args.getValue("filter").jsonObject.getValue("categories").jsonArray.size == 1)
    }
}

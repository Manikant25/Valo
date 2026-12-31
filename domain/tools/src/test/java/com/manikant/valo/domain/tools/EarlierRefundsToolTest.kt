package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * #243 QA-07 in chat: a refund this month of a purchase made last month lowers this month's spend.
 * The answer must say so, not show a bare total that can be negative.
 */
class EarlierRefundsToolTest {

    private fun spend(ledger: ToolLedger): JsonObject {
        val call = ToolCall(
            "get_total_spend",
            JsonObject(mapOf("range" to JsonPrimitive("this_month"), "view" to JsonPrimitive("spent"))),
        )
        return (ToolExecutor(ledger).execute(call) as ToolOutcome.Done).json
    }

    @Test
    fun `a refund of last month's purchase is named beside the total`() {
        val refund = DecemberLedger.txn(
            "groceries-back",
            "2026-12-15",
            DecemberLedger.account,
            TxnKind.REFUND,
            DecemberLedger.rupees(2_000),
            direction = Direction.CREDIT,
        )
        val snapshot = DecemberLedger.snapshot.copy(
            transactions = DecemberLedger.transactions + refund,
            links = DecemberLedger.snapshot.links + TxnLink("groceries-back", "groceries-nov", LinkType.REFUND_OF),
        )
        val result = spend(ToolLedger(snapshot, DecemberLedger.today, NumberingStyle.Indian))
        assertEquals("₹2,000", result.getValue("refunds_of_earlier_purchases").jsonPrimitive.content)
    }

    @Test
    fun `without such refunds the result is unchanged`() {
        val result = spend(ToolLedger(DecemberLedger.snapshot, DecemberLedger.today, NumberingStyle.Indian))
        assertNull(result["refunds_of_earlier_purchases"])
    }
}

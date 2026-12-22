package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.core.ui.money.MoneyChannel
import com.manikant.valo.domain.tools.InvalidCall
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.feature.assistant.impl.ResultCard.Direction
import com.manikant.valo.feature.assistant.impl.ResultCard.RowLabel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultCardTest {

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun done(tool: String, result: String, args: String = "{}") =
        ToolOutcome.Done(ToolCall(tool, json(args)), json(result))

    private val byCategory = done(
        "get_total_spend",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "view": "spent", "total": "₹64,455.67",
           "transaction_count": 73, "coverage_pct": 97,
           "by_category": [{"name": "rent", "amount": "₹24,000"}, {"name": "food_delivery", "amount": "₹6,844"},
                           {"name": "2 others", "amount": "₹1,200"}]}""",
        """{"range": "this_month", "view": "spent", "group_by": "category"}""",
    )

    private val compare = done(
        "compare_periods",
        """{"currency": "INR", "view": "spent", "period_a": "1 Dec – 31 Dec", "total_a": "₹64,455.67",
           "period_b": "1 Nov – 30 Nov", "total_b": "₹74,708.67", "change": "₹10,253 less (14%)",
           "days_a": 31, "days_b": 30}""",
    )

    @Test
    fun `a spend result becomes a card with its total, lines sized to the largest, and coverage`() {
        val card = ResultCard.of(listOf(byCategory)) as ResultCard.Spend
        assertEquals("₹64,455.67", card.total.text)
        assertEquals(73, card.transactions)
        assertEquals(97, card.coveragePercent)
        assertEquals(
            listOf(RowLabel.Category("rent"), RowLabel.Category("food_delivery"), RowLabel.Others(2)),
            card.rows.map { it.label },
        )
        assertEquals(1f, card.rows[0].fraction)
        assertEquals(6_844f / 24_000f, card.rows[1].fraction, 0.0001f)
        assertEquals(false, card.filtered)
    }

    @Test
    fun `channels get the money map's channels, and a filtered total says so`() {
        val run = done(
            "get_total_spend",
            """{"currency": "INR", "period": "1 Dec – 31 Dec", "view": "spent", "total": "₹6,300",
               "by_channel": [{"name": "credit_card", "amount": "₹4,000"},
                              {"name": "account", "amount": "₹2,300"}]}""",
            """{"range": "this_month", "view": "spent", "group_by": "channel",
               "filter": {"categories": ["groceries"]}}""",
        )
        val card = ResultCard.of(listOf(run)) as ResultCard.Spend
        assertEquals(
            listOf(RowLabel.Channel(MoneyChannel.Card), RowLabel.Channel(MoneyChannel.Upi)),
            card.rows.map { it.label },
        )
        assertTrue(card.filtered)
        assertNull(card.coveragePercent)
    }

    @Test
    fun `a comparison knows which way it went from the totals, not from the words`() {
        val card = ResultCard.of(listOf(compare)) as ResultCard.Comparison
        assertEquals(Direction.LESS, card.direction)
        assertEquals(1f, card.b.fraction)
        assertEquals(6_445_567f / 7_470_867f, card.a.fraction, 0.0001f)
        assertEquals(31 to 30, card.days)
        assertEquals("₹10,253 less (14%)", card.change)

        val more = done(
            "compare_periods",
            """{"currency": "INR", "view": "spent", "period_a": "a", "total_a": "₹2,000", "period_b": "b",
               "total_b": "₹1,000", "change": "₹1,000 more (100%)"}""",
        )
        val moreCard = ResultCard.of(listOf(more)) as ResultCard.Comparison
        assertEquals(Direction.MORE, moreCard.direction)
        assertNull(moreCard.days)
    }

    @Test
    fun `a cash flow total gets the in, out and difference card`() {
        val run = done(
            "get_total_spend",
            """{"currency": "INR", "period": "1 Dec – 31 Dec", "view": "cash_flow", "money_in": "₹1,63,270.44",
               "money_out": "₹1,41,437.07", "net": "₹21,833.37", "transaction_count": 91}""",
        )
        val card = ResultCard.of(listOf(run)) as ResultCard.CashFlow
        assertEquals("₹1,41,437.07", card.moneyOut.text)
        assertEquals(14_143_707L, card.moneyOut.minor)
    }

    @Test
    fun `the card comes from the last result that has one, and none without figures`() {
        val owed = done("get_owed", """{"currency": "INR", "total_owed": "₹20,304.85", "accounts": []}""")
        assertTrue(ResultCard.of(listOf(byCategory, owed)) is ResultCard.Spend)
        assertTrue(ResultCard.of(listOf(byCategory, compare)) is ResultCard.Comparison)
        assertNull(ResultCard.of(listOf(owed)))
        assertNull(ResultCard.of(emptyList()))
        val noPayday = done("get_total_spend", """{"currency": "INR", "unavailable": "no_payday", "message": "…"}""")
        assertNull(ResultCard.of(listOf(noPayday)))
        val rejected = ToolOutcome.Rejected(ToolCall("get_total_spend"), InvalidCall("get_total_spend", emptyList()))
        assertNull(ResultCard.of(listOf(rejected)))
    }

    @Test
    fun `every figure and name on a card is in its own tool result, as written`() {
        listOf(byCategory, compare).forEach { run ->
            val result = run.json.toString()
            val shown = when (val card = checkNotNull(ResultCard.of(listOf(run)))) {
                is ResultCard.Spend -> listOf(card.period, card.total.text) + card.rows.map { it.amount.text }

                is ResultCard.Comparison ->
                    listOf(card.a.label, card.a.total.text, card.b.label, card.b.total.text, card.change)

                is ResultCard.CashFlow -> listOf(card.moneyOut.text, card.moneyIn.text, card.net.text)
            }
            shown.forEach { assertTrue("$it isn't in $result", result.contains(it)) }
        }
    }

    @Test
    fun `an amount that doesn't read back only loses its bar, never its text`() {
        val odd = done(
            "get_total_spend",
            """{"currency": "XYZ", "view": "spent", "total": "about 5",
               "by_merchant": [{"name": "A", "amount": "??"}]}""",
        )
        val card = ResultCard.of(listOf(odd)) as ResultCard.Spend
        assertEquals("about 5", card.total.text)
        assertEquals(0f, card.rows.single().fraction)
    }

    @Test
    fun `a finished answer has a card, and a streaming, stopped or failed one doesn't`() {
        val finished = ChatMessage.FromValo(1, "₹64,455.67", streaming = false, toolRuns = listOf(byCategory))
        assertTrue(finished.card is ResultCard.Spend)
        assertNull(finished.copy(streaming = true).card)
        assertNull(finished.copy(stopped = true).card)
        assertNull(finished.copy(failure = FailureReason.MODEL_ERROR).card)
    }
}

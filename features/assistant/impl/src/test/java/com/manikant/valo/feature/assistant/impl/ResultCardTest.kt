package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.core.ui.money.MoneyChannel
import com.manikant.valo.domain.tools.InvalidCall
import com.manikant.valo.domain.tools.OWED_NOT_KNOWN
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.feature.assistant.impl.ResultCard.Direction
import com.manikant.valo.feature.assistant.impl.ResultCard.RowLabel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val goals = done("get_goal_status", """{"currency": "INR", "unavailable": "goal_progress", "message": "…"}""")
        assertTrue(ResultCard.of(listOf(byCategory, goals)) is ResultCard.Spend)
        assertTrue(ResultCard.of(listOf(byCategory, compare)) is ResultCard.Comparison)
        assertNull(ResultCard.of(listOf(goals)))
        assertNull(ResultCard.of(emptyList()))
        val noPayday = done("get_total_spend", """{"currency": "INR", "unavailable": "no_payday", "message": "…"}""")
        assertNull(ResultCard.of(listOf(noPayday)))
        val rejected = ToolOutcome.Rejected(ToolCall("get_total_spend"), InvalidCall("get_total_spend", emptyList()))
        assertNull(ResultCard.of(listOf(rejected)))
    }

    private val owed = done(
        "get_owed",
        """{"currency": "INR", "total_owed": "₹20,304.85", "accounts": [
             {"name": "KSTRBK Credit Card ••8148", "owed": "₹14,929.85", "bill_unpaid": "₹17,559.85",
              "bill_due_date": "7 Jan 2027", "bill_overdue": false},
             {"name": "AMBRBK Credit Card ••9664", "owed": "₹5,375", "bill_unpaid": "₹0",
              "bill_due_date": "23 Dec"}]}""",
    )
    private val dues = done(
        "get_upcoming_dues",
        """{"currency": "INR", "period": "1 Jan – 31 Jan", "open_count": 2, "open_total": "₹22,349", "paid_count": 1,
           "dues": [{"label": "Greenleaf Home Finance", "kind": "emi", "date": "5 Jan", "amount": "₹21,350"},
                    {"label": "NetNova Broadband", "kind": "bill", "date": "7 Jan", "amount": "₹999", "overdue": true}],
           "more": 3}""",
    )
    private val safe = done(
        "get_safe_to_spend",
        """{"currency": "INR", "per_day": "₹25,093", "available_until_payday": "₹7,77,910.20", "days_left": 31,
           "payday": "31 Jan 2027", "held": "₹8,21,735.55", "card_bills": "₹17,559.85", "other_bills": "₹26,265.50",
           "some_balances_unknown": true}""",
    )
    private val afford = done(
        "check_affordability",
        """{"currency": "INR", "price": "₹8,000", "affordable": true, "available_until_payday_before": "₹7,77,910.20",
           "available_until_payday_after": "₹7,69,910.20", "per_day_after": "₹24,835", "days_left": 31}""",
    )
    private val recurring = done(
        "get_recurring",
        """{"currency": "INR", "active_count": 9, "payments": [
             {"name": "Greenleaf Home Finance", "kind": "emi", "every": "month", "amount": "₹21,350", "next": "5 Jan 2027"},
             {"name": "Streamly", "kind": "subscription", "every": "month", "amount": "₹649", "next": "14 Jan 2027",
              "price_rise": "₹499 to ₹649 on 14 Jun"}], "more": 1}""",
    )
    private val refunds = done(
        "get_pending_refunds",
        """{"currency": "INR", "count": 1, "total": "₹3,318", "waiting": [{"payee": "Bazaarly", "amount": "₹3,318",
           "failed_on": "29 Dec", "days_waiting": 2, "instrument": "ZENBNK A/c ••8744"}]}""",
    )
    private val transactions = done(
        "list_transactions",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "matching": 3, "shown": 1, "rows": [{"date": "11 Dec",
           "amount": "−₹903.83", "kind": "purchase", "payee": "Citypowerboard", "category": "bills_utilities",
           "instrument": "TIDEBK A/c ••9363"}]}""",
    )
    private val avoidable = done(
        "get_avoidable_costs",
        """{"currency": "INR", "period": "1 Jan – 31 Dec", "total": "₹1,689.50", "by_type": [
             {"type": "interest", "amount": "₹1,028.70"}, {"type": "card_fee", "amount": "₹590"},
             {"type": "bank_fee", "amount": "₹70.80"}], "largest": []}""",
    )
    private val unexplained = done(
        "get_unexplained_outflows",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "coverage_pct": 97, "unexplained_total": "₹1,400",
           "outflows": [{"instrument": "Cash", "put_in": "₹1,000", "logged": "₹0", "unexplained": "₹1,000",
                         "estimated": true}]}""",
    )
    private val balance = done(
        "explain_balance_change",
        """{"currency": "INR", "period": "1 Dec – 31 Dec", "money_in": "₹1,63,270.44", "money_out": "₹1,41,437.07",
           "out_by_kind": [{"kind": "card_bill_payment", "amount": "₹50,576.13"}, {"kind": "purchase", "amount": "₹48,525.24"}],
           "largest": []}""",
    )
    private val cut = done(
        "simulate_cut",
        """{"currency": "INR", "based_on": "the last 90 days", "spent_in_90_days": "₹10,230", "cut_percent": 40,
           "monthly_saving": "₹1,364"}""",
    )

    private val everyCard = listOf(
        byCategory, compare, owed, dues, safe, afford, recurring, refunds, transactions, avoidable, unexplained,
        balance, cut,
    )

    @Test
    fun `every tool with figures gets its own kind of card`() {
        assertEquals(
            listOf(
                ResultCard.Spend::class, ResultCard.Comparison::class, ResultCard.Owed::class, ResultCard.Dues::class,
                ResultCard.SafeToSpend::class, ResultCard.Affordability::class, ResultCard.Recurring::class,
                ResultCard.Refunds::class, ResultCard.Transactions::class, ResultCard.AvoidableCosts::class,
                ResultCard.Unexplained::class, ResultCard.BalanceChange::class, ResultCard.Cut::class,
            ),
            everyCard.map { checkNotNull(ResultCard.of(listOf(it)))::class },
        )
    }

    @Test
    fun `every figure and name on a card is in its own tool result, as written`() {
        everyCard.forEach { run ->
            val result = run.json.toString()
            figures(checkNotNull(ResultCard.of(listOf(run)))).filter { it.isNotEmpty() }.forEach {
                assertTrue("$it isn't in $result", result.contains(it))
            }
        }
    }

    @Test
    fun `affordability shows only what is left after the purchase`() {
        val card = ResultCard.of(listOf(afford)) as ResultCard.Affordability
        assertEquals("₹7,69,910.20", card.leftAfter.text)
        assertTrue(figures(card).none { it == "₹7,77,910.20" })
        assertTrue(card.affordable)
    }

    @Test
    fun `lists keep their flags, kinds and how many were left out`() {
        val owedCard = ResultCard.of(listOf(owed)) as ResultCard.Owed
        assertEquals("7 Jan 2027", owedCard.accounts[0].dueDate)
        assertEquals("₹17,559.85", owedCard.accounts[0].billUnpaid?.text)
        // ₹0 left on the bill: it's paid, so no unpaid amount to show.
        assertNull(owedCard.accounts[1].billUnpaid)
        assertFalse(owedCard.accounts.any { it.notKnown })
        val unknown = done(
            "get_owed",
            """{"currency": "INR", "total_owed": "₹0", "accounts_not_known": 1, "accounts": [
                 {"name": "Card ••9876", "owed": "${OWED_NOT_KNOWN}", "bill_paid": true}]}""",
        )
        val unknownCard = ResultCard.of(listOf(unknown)) as ResultCard.Owed
        assertTrue("a card with no statement owes an amount not known yet", unknownCard.accounts.single().notKnown)
        assertNull(unknownCard.accounts.single().creditBalance)
        val duesCard = ResultCard.of(listOf(dues)) as ResultCard.Dues
        assertEquals(listOf(false, true), duesCard.items.map { it.overdue })
        assertEquals(3, duesCard.more)
        val repeats = ResultCard.of(listOf(recurring)) as ResultCard.Recurring
        assertEquals("₹499 to ₹649 on 14 Jun", repeats.items[1].priceRise)
        assertEquals(1, repeats.more)
        val costs = ResultCard.of(listOf(avoidable)) as ResultCard.AvoidableCosts
        assertEquals(RowLabel.Kind("interest"), costs.byType[0].label)
        assertEquals(1f, costs.byType[0].fraction)
        val list = ResultCard.of(listOf(transactions)) as ResultCard.Transactions
        assertEquals(3, list.matching)
        assertEquals("−₹903.83", list.rows.single().amount.text)
        assertTrue((ResultCard.of(listOf(safe)) as ResultCard.SafeToSpend).someBalancesUnknown)
    }

    /** Every text a card puts on screen that comes from the result. */
    @Suppress("CyclomaticComplexMethod") // One branch per kind of card.
    private fun figures(card: ResultCard): List<String> = when (card) {
        is ResultCard.Spend -> listOf(card.period, card.total.text) + card.rows.map { it.amount.text }

        is ResultCard.Comparison -> listOf(
            card.a.label,
            card.a.total.text,
            card.b.label,
            card.b.total.text,
            card.change,
        )

        is ResultCard.CashFlow -> listOf(card.moneyOut.text, card.moneyIn.text, card.net.text)

        is ResultCard.Owed -> listOf(card.total.text) + card.accounts.flatMap {
            listOfNotNull(it.name, it.owed.text, it.billUnpaid?.text, it.dueDate)
        }

        is ResultCard.Dues -> listOf(card.period, card.openTotal.text) + card.items.flatMap {
            listOf(it.label, it.date, it.amount.text)
        }

        is ResultCard.SafeToSpend -> listOf(
            card.perDay.text,
            card.available.text,
            card.payday,
            card.held.text,
            card.cardBills.text,
            card.otherBills.text,
        )

        is ResultCard.Affordability -> listOf(card.price.text, card.leftAfter.text, card.perDayAfter.text)

        is ResultCard.Recurring -> card.items.flatMap {
            listOfNotNull(it.name, it.amount.text, it.every, it.next, it.priceRise)
        }

        is ResultCard.Refunds -> listOf(card.total.text) + card.items.flatMap {
            listOfNotNull(it.payee, it.amount.text, it.failedOn, it.instrument)
        }

        is ResultCard.Transactions -> listOf(card.period) + card.rows.flatMap {
            listOfNotNull(it.date, it.amount.text, it.payee, it.instrument)
        }

        is ResultCard.AvoidableCosts -> listOf(card.period, card.total.text) + card.byType.map { it.amount.text }

        is ResultCard.Unexplained -> listOf(card.period, card.total.text) + card.items.flatMap {
            listOf(it.instrument, it.putIn.text, it.logged.text, it.unexplained.text)
        }

        is ResultCard.BalanceChange -> listOf(card.period, card.moneyIn.text, card.moneyOut.text) +
            card.outByKind.map { it.amount.text }

        is ResultCard.Cut -> listOf(card.monthlySaving.text, card.spentIn90Days.text)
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

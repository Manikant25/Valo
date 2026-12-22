package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateAnswersTest {

    private val indian = TemplateAnswers(NumberingStyle.Indian)
    private val today = date("2026-12-11")

    private fun held(id: String, paise: Long?) =
        HeldBalance(id, InstrumentType.BANK_ACCOUNT, paise?.let(::inr), BalanceSource.REPORTED, today)

    private fun available(held: Long, cards: Long, bills: Long, available: Long, perDay: Long, days: Int = 20) =
        SafeToSpend.Available(
            today = today,
            payday = date("2026-12-31"),
            daysLeft = days,
            balances = listOf(held("acct", held)),
            held = inr(held),
            cardBills = emptyList(),
            cardBillsTotal = inr(cards),
            bills = emptyList(),
            billsTotal = inr(bills),
            goalSavings = inr(0),
            buffer = inr(0),
            available = inr(available),
            perDay = inr(perDay),
        )

    @Test
    fun `safe to spend reads its numbers back`() {
        val result = available(1_50_000_00, 10_000_00, 1_000_00, 1_39_000_00, 6_950_00)
        assertEquals(
            "You can safely spend ₹6,950 a day until payday on 31 Dec. " +
                "That's ₹1,39,000 over 20 days, after ₹11,000 of bills and dues.",
            indian.safeToSpend(result),
        )
        assertEquals(
            "You can safely spend ₹6,950 a day until payday on 31 Dec. " +
                "That's ₹139,000 over 20 days, after ₹11,000 of bills and dues.",
            TemplateAnswers(NumberingStyle.International).safeToSpend(result),
        )
        assertGrounded(
            indian.safeToSpend(result),
            listOf(result.perDay, result.available, result.duesTotal),
            listOf(result.payday),
        )
    }

    @Test
    fun `safe to spend when short, when nothing is left, when incomplete and when it can't be worked out`() {
        assertEquals(
            "Bills and dues before payday on 31 Dec come to ₹60,000, ₹16,000 more than you have. " +
                "There's nothing safe to spend today.",
            indian.safeToSpend(available(44_000_00, 60_000_00, 0, -16_000_00, 0)),
        )
        assertEquals(
            "After bills and dues, ₹10.50 is left until payday on 31 Dec: there's nothing safe to spend today.",
            indian.safeToSpend(available(10_10_50, 10_00_00, 0, 10_50, 0)),
        )
        val incomplete = available(
            1_000_00,
            0,
            0,
            1_000_00,
            50_00,
        ).copy(balances = listOf(held("acct", 1_000_00), held("cash", null)))
        assertTrue(
            indian.safeToSpend(incomplete).endsWith("I don't know the balance of 1 account yet, so this may be low."),
        )
        assertEquals(
            "I can't work out safe-to-spend yet: I haven't found a regular payday. " +
                "Tell me when you're paid and I'll spread your money to it.",
            indian.safeToSpend(SafeToSpend.Unavailable(today, SafeToSpend.Reason.NO_PAYDAY)),
        )
    }

    @Test
    fun `dues name the next and the overdue one`() {
        val cycles = listOf(
            CardCycle("card", date("2026-11-22"), date("2026-12-10"), inr(20_611_82), inr(1_030_59), inr(5_000_00)),
        )
        val txns = listOf("2026-09-20", "2026-10-20", "2026-11-20").mapIndexed { i, on ->
            txn(
                "t$i",
                on,
                ACCOUNT,
                TxnKind.PURCHASE,
                119_00,
                category = "subscriptions",
                counterparty = "tunebox@zenora",
                merchant = "k-tunebox",
            )
        }
        val view = DuesEngine(snapshot(txns, cycles = cycles)).upcoming(DateRange(today, date("2026-12-31")))
        val text = TemplateAnswers(NumberingStyle.Indian, names = mapOf("card" to "Amberline card")).dues(view)
        assertEquals(
            "You have 2 dues from 11 Dec to 31 Dec, ₹15,730.82 in all. Next: Tunebox, ₹119 on 20 Dec. " +
                "Overdue: Amberline card bill, ₹15,611.82 since 10 Dec.",
            text,
        )
        assertGrounded(
            text,
            view.dues.map { it.amount } + view.total,
            view.dues.map { it.date } + view.range.start + view.range.endInclusive,
        )
        assertEquals(
            "Nothing is due from 11 Dec to 31 Dec.",
            indian.dues(DuesView(view.range, today, emptyList(), inr(0))),
        )
    }

    @Test
    fun `recurring payments with a price increase`() {
        val txns = listOf(1_650_00L, 1_650_00L, 1_850_00L, 1_850_00L).mapIndexed { i, paise ->
            txn(
                "c$i",
                "2026-0${i + 1}-15",
                CARD,
                TxnKind.PURCHASE,
                paise,
                category = "subscriptions",
                counterparty = "CLOUDDESK*PUN",
                merchant = "k-clouddesk",
            )
        }
        val view = RecurringEngine(snapshot(txns)).recurring(date("2026-04-20"))
        assertEquals(
            "I found 1 recurring payment: 1 subscription. Next: Clouddesk, ₹1,850 on 15 May. " +
                "Clouddesk went from ₹1,650 to ₹1,850 on 15 Mar.",
            indian.recurring(view),
        )
        assertEquals("I haven't found any recurring payments yet.", indian.recurring(RecurringView(today, emptyList())))
    }

    @Test
    fun `pending refunds, avoidable costs and anomalies`() {
        val failed =
            txn(
                "f",
                "2026-12-29",
                ACCOUNT,
                TxnKind.FAILED,
                3_318_00,
                counterparty = "BAZAARLY",
                merchant = "k-bazaarly",
            )
        val waiting = MoneyWaitingEngine(snapshot(listOf(failed))).pendingRefunds(date("2026-12-31"))
        assertEquals(
            "₹3,318 from a failed payment to Bazaarly on 29 Dec hasn't come back yet (2 days).",
            indian.pendingRefunds(waiting),
        )
        assertEquals(
            "No failed payments are waiting for a refund.",
            indian.pendingRefunds(PendingRefundsView(today, emptyList(), inr(0))),
        )

        val fees = listOf(
            txn("i", "2026-02-22", CARD, TxnKind.INTEREST, 1_028_70, counterparty = "FINANCE CHARGES"),
            txn("s", "2026-03-31", ACCOUNT, TxnKind.FEE, 17_70, counterparty = "SMS ALERT CHARGES"),
        )
        val costs = MoneyWaitingEngine(snapshot(fees)).avoidableCosts(DateRange(date("2026-01-01"), date("2026-12-31")))
        assertEquals(
            "You paid ₹1,046.40 in interest and fees from 1 Jan to 31 Dec: ₹1,028.70 interest and ₹17.70 bank charges.",
            indian.avoidableCosts(costs),
        )

        val anomaly =
            Anomaly(
                AnomalyType.POSSIBLE_DUPLICATE,
                "b",
                date("2026-03-05"),
                "acct",
                "k-grocer",
                "Grocer",
                inr(799_00),
                duplicateOf = "a",
            )
        assertEquals(
            "1 charge stands out on 5 Mar: ₹799 to Grocer on 5 Mar may be a duplicate charge.",
            indian.anomalies(AnomaliesView(DateRange.day(date("2026-03-05")), listOf(anomaly))),
        )
    }

    @Test
    fun `spent, owed and coverage`() {
        val txns = listOf(
            txn("a", "2026-01-10", CARD, TxnKind.PURCHASE, 5_000_00),
            txn("b", "2026-01-12", ACCOUNT, TxnKind.PURCHASE, 1_200_00),
        )
        val snapshot =
            snapshot(
                txns,
                cycles = listOf(
                    CardCycle("card", date("2026-01-18"), date("2026-02-07"), inr(5_000_00), inr(250_00), inr(0)),
                ),
            )
        assertEquals(
            "You spent ₹6,200 from 1 Jan to 31 Jan, across 2 transactions.",
            indian.spent(SpendEngine(snapshot).spent(JANUARY)),
        )
        assertEquals(
            "You owe ₹5,000 on your cards and pay-later accounts. The next bill is card: ₹5,000 due on 7 Feb.",
            indian.owed(OwedEngine(snapshot).owed(JANUARY)),
        )
        val paidEarlier = snapshot(
            txns + txn("paid", "2026-01-20", CARD, TxnKind.CARD_BILL_PAYMENT, 9_000_00, direction = Direction.CREDIT),
        )
        assertEquals(
            "You owe ₹0 on your cards and pay-later accounts. What card owes isn't known yet: import a statement.",
            indian.owed(OwedEngine(paidEarlier).owed(JANUARY)),
        )
        assertEquals(
            "All of your spending from 1 Jan to 31 Jan is accounted for.",
            indian.coverage(CoverageEngine(snapshot).coverage(JANUARY)),
        )
    }

    @Test
    fun `dates outside the reference year carry the year`() {
        assertEquals("7 Jan 2027", DateText.short(date("2027-01-07"), 2026))
        assertEquals("31 Dec", DateText.short(date("2026-12-31"), 2026))
    }

    /** Every amount and date in [text] is one of [amounts] and [dates], as the answer formats them. */
    private fun assertGrounded(text: String, amounts: List<Money>, dates: List<LocalDate>) {
        val allowedAmounts = amounts.map { MoneyFormat.format(it, NumberingStyle.Indian) }.toSet()
        AMOUNT.findAll(text).forEach { assertTrue("${it.value} in: $text", it.value in allowedAmounts) }
        val allowedDates = dates.map { DateText.short(it, today.year) }.toSet()
        DATE.findAll(text).forEach { assertTrue("${it.value} in: $text", it.value in allowedDates) }
    }

    private companion object {
        val AMOUNT = Regex("₹[0-9,]+(\\.[0-9]+)?")
        val DATE = Regex("\\b[0-9]{1,2} (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\\b")
    }
}

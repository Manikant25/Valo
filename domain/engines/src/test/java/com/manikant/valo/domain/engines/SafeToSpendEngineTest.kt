package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeToSpendEngineTest {

    private val today = date("2026-12-11")
    private val payday = Payday("k-acme", PaydayRule.LastDayOfMonth, inr(1_18_500_00), listOf(date("2026-11-30")))

    /** ₹50,000 reported on 1 Dec, then a ₹5,000 debit-card spend with no balance printed. */
    private val account = listOf(
        txn("salary", "2026-12-01", ACCOUNT, TxnKind.INCOME, 1_18_500_00).copy(balanceAfter = inr(50_000_00)),
        txn("shop", "2026-12-05", DEBIT_CARD, TxnKind.PURCHASE, 5_000_00),
    )

    /** ₹1,000 a month from the account on the 15th, and ₹649 a month on the card on the 12th. */
    private val recurring = listOf("2026-09", "2026-10", "2026-11").flatMap { month ->
        listOf(
            txn("gym-$month", "$month-15", ACCOUNT, TxnKind.PURCHASE, 1_000_00, merchant = "k-gym"),
            txn(
                "tv-$month",
                "$month-12",
                CARD,
                TxnKind.PURCHASE,
                649_00,
                merchant = "k-tv",
                category = "subscriptions",
            ),
        )
    }
    private val cardBill =
        CardCycle("card", date("2026-12-01"), date("2026-12-20"), inr(10_000_00), inr(500_00), inr(0))

    private fun safe(
        txns: List<Transaction> = account + recurring,
        cycles: List<CardCycle> = listOf(cardBill),
        payday: Payday? = this.payday,
        anchors: List<BalanceAnchor> = emptyList(),
        goals: Long = 0,
        buffer: Long = 0,
    ): SafeToSpend = SafeToSpendEngine(snapshot(txns, cycles = cycles))
        .today(today, payday, anchors, inr(goals), inr(buffer))

    @Test
    fun `held minus bills before payday, spread over the days left`() {
        val result = safe() as SafeToSpend.Available
        assertEquals(date("2026-12-31"), result.payday)
        assertEquals(20, result.daysLeft)
        assertEquals(inr(45_000_00), result.held)
        assertEquals(inr(10_000_00), result.cardBillsTotal)
        assertEquals(listOf("card"), result.cardBills.map { it.instrumentId })
        // The card subscription joins the card's next bill; only the gym leaves the account.
        assertEquals(listOf("k-gym"), result.bills.map { it.payeeId })
        assertEquals(inr(1_000_00), result.billsTotal)
        assertEquals(inr(11_000_00), result.duesTotal)
        assertEquals(inr(34_000_00), result.available)
        assertEquals(inr(1_700_00), result.perDay)
        assertNull(result.shortfall)
    }

    @Test
    fun `balances not known are listed and not counted`() {
        val result = safe() as SafeToSpend.Available
        assertFalse(result.complete)
        assertEquals(
            setOf("lite", "wallet", "cash"),
            result.balances.filter { it.balance == null }.map { it.instrumentId }.toSet(),
        )
        assertEquals(BalanceSource.REPORTED, result.balances.single { it.instrumentId == "acct" }.source)
    }

    @Test
    fun `a cash count is counted, and a later anchor beats an older reported balance`() {
        val anchors = listOf(
            BalanceAnchor("cash", date("2026-12-10"), inr(2_000_00)),
            BalanceAnchor("acct", date("2026-12-08"), inr(40_000_00)),
        )
        val result = safe(anchors = anchors) as SafeToSpend.Available
        assertEquals(inr(42_000_00), result.held)
        assertEquals(BalanceSource.ANCHOR, result.balances.single { it.instrumentId == "acct" }.source)
    }

    @Test
    fun `goal savings and the buffer are set aside`() {
        val result = safe(goals = 4_000_00, buffer = 2_000_00) as SafeToSpend.Available
        assertEquals(inr(28_000_00), result.available)
        assertEquals(inr(1_400_00), result.perDay)
    }

    @Test
    fun `per day is rounded down to whole rupees`() {
        val odd = listOf(txn("in", "2026-12-01", ACCOUNT, TxnKind.INCOME, 1_00).copy(balanceAfter = inr(1_000_50)))
        val result = safe(txns = odd, cycles = emptyList(), payday = payday.copy(rule = PaydayRule.DayOfMonth(14)))
        result as SafeToSpend.Available
        assertEquals(3, result.daysLeft)
        assertEquals(inr(1_000_50), result.available)
        assertEquals(inr(333_00), result.perDay)
    }

    @Test
    fun `dues above what is held are a shortfall and nothing is safe to spend`() {
        val big = cardBill.copy(totalDue = inr(60_000_00))
        val result = safe(cycles = listOf(big)) as SafeToSpend.Available
        assertEquals(inr(-16_000_00), result.available)
        assertEquals(inr(16_000_00), result.shortfall)
        assertEquals(inr(0), result.perDay)
    }

    @Test
    fun `bills due on or after payday wait for the salary`() {
        val later = cardBill.copy(dueDate = date("2026-12-31"))
        val result = safe(cycles = listOf(later)) as SafeToSpend.Available
        assertTrue(result.cardBills.isEmpty())
        assertEquals(inr(44_000_00), result.available)
    }

    @Test
    fun `a failed debit holds money until its reversal`() {
        val failed = listOf(txn("fail", "2026-12-06", ACCOUNT, TxnKind.FAILED, 3_000_00))
        val held = (safe(txns = account + failed) as SafeToSpend.Available).held
        assertEquals(inr(42_000_00), held)
        val reversed = failed + txn("rev", "2026-12-09", ACCOUNT, TxnKind.REVERSAL, 3_000_00)
        assertEquals(inr(45_000_00), (safe(txns = account + reversed) as SafeToSpend.Available).held)
    }

    @Test
    fun `without a payday or a bank balance it says so instead of guessing`() {
        assertEquals(SafeToSpend.Unavailable(today, SafeToSpend.Reason.NO_PAYDAY), safe(payday = null))
        val noBalance = listOf(txn("shop", "2026-12-05", ACCOUNT, TxnKind.PURCHASE, 5_000_00))
        assertEquals(SafeToSpend.Unavailable(today, SafeToSpend.Reason.NO_BALANCE), safe(txns = noBalance))
    }

    @Test
    fun `on payday the period runs to the next one`() {
        val result = SafeToSpendEngine(snapshot(account)).today(date("2026-12-31"), payday) as SafeToSpend.Available
        assertEquals(date("2027-01-31"), result.payday)
        assertEquals(31, result.daysLeft)
    }
}

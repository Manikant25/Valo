package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * #243 QA-16: the O-11 safety buffer and the goals' savings come off safe-to-spend. ₹50,000 held
 * on 11 Dec, payday on the 31st (20 days left), no dues. Made-up amounts.
 */
class SetAsidesTest {

    private val today = date("2026-12-11")
    private val payday = Payday("k-acme", PaydayRule.LastDayOfMonth, inr(90_000_00), listOf(date("2026-11-30")))
    private val snapshot = snapshot(
        listOf(txn("salary", "2026-12-01", ACCOUNT, TxnKind.INCOME, 90_000_00).copy(balanceAfter = inr(50_000_00))),
    )

    /** ₹24,000 to save by the end of June 2027: 7 months from December, ₹3,429 a month (rounded up). */
    private val trip = Goal("trip", "Trip", inr(24_000_00), date("2027-06-30"), GoalTracking.VIRTUAL_ENVELOPE)

    private fun safe(setAsides: SetAsides) =
        SafeToSpendEngine(snapshot).today(today, payday, emptyList(), setAsides) as SafeToSpend.Available

    @Test
    fun `without set-asides nothing changes`() {
        val result = safe(SetAsides.NONE)
        assertEquals(inr(50_000_00), result.available)
        assertEquals(inr(0), result.goalSavings)
        assertEquals(inr(0), result.buffer)
    }

    @Test
    fun `the safety buffer is never spendable`() {
        val result = safe(SetAsides(buffer = inr(20_000_00)))
        assertEquals(inr(20_000_00), result.buffer)
        assertEquals(inr(30_000_00), result.available)
        assertEquals(inr(1_500_00), result.perDay)
    }

    @Test
    fun `a goal's monthly saving is set aside until it goes in`() {
        val result = safe(SetAsides(goals = listOf(trip)))
        assertEquals(inr(3_429_00), result.goalSavings)
        assertEquals(inr(46_571_00), result.available)

        // ₹2,000 put in this pay period (since the 30 Nov payday): only the rest is still kept back.
        val paidIn = GoalContribution("c1", "trip", date("2026-12-05"), inr(2_000_00))
        val after = safe(SetAsides(goals = listOf(trip), contributions = listOf(paidIn)))
        // ₹22,000 left over 7 months is ₹3,143 a month; ₹2,000 of it went in already.
        assertEquals(inr(1_143_00), after.goalSavings)
    }

    @Test
    fun `a goal already reached, or saved for this period, keeps nothing back`() {
        val done = GoalContribution("c1", "trip", date("2026-10-01"), inr(24_000_00))
        assertEquals(inr(0), safe(SetAsides(goals = listOf(trip), contributions = listOf(done))).goalSavings)
        val enough = GoalContribution("c2", "trip", date("2026-12-02"), inr(5_000_00))
        assertEquals(inr(0), safe(SetAsides(goals = listOf(trip), contributions = listOf(enough))).goalSavings)
    }

    @Test
    fun `goal savings and the buffer add up, and a buffer in another currency with no rate counts nothing`() {
        val result = safe(SetAsides(goals = listOf(trip), buffer = inr(10_000_00)))
        assertEquals(inr(50_000_00 - 3_429_00 - 10_000_00), result.available)
        assertEquals(inr(0), safe(SetAsides(buffer = Money(100_00, Currency.EUR))).buffer)
    }
}

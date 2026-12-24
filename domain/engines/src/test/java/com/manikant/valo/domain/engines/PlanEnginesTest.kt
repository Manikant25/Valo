package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Plan engines: goals, the cut simulator, budgets and affordability. Synthetic figures only. */
class PlanEnginesTest {

    private val today = date("2026-12-11")

    // ---- CutSimulator ------------------------------------------------------------------------

    @Test
    fun `a cut saves its share of the last 90 days per 30 days, rounded down to whole units`() {
        val ledger = snapshot(
            listOf(
                txn("a", "2026-10-01", ACCOUNT, TxnKind.PURCHASE, 3_000_00, category = "food_delivery"),
                txn("b", "2026-11-20", ACCOUNT, TxnKind.PURCHASE, 3_001_00, category = "food_delivery"),
                txn("c", "2026-12-01", ACCOUNT, TxnKind.PURCHASE, 9_000_00, category = "groceries"),
                // Outside the 90 days.
                txn("old", "2026-08-01", ACCOUNT, TxnKind.PURCHASE, 50_000_00, category = "food_delivery"),
            ),
        )
        val range = CutSimulator.lastNinetyDays(today)
        assertEquals(date("2026-09-13"), range.start)

        val all = CutSimulator(ledger).simulate(range, 10)
        assertEquals(inr(15_001_00), all.spent)
        // 15,001 × 10% ÷ 3 = 500.03 → 500.
        assertEquals(inr(500_00), all.monthlySaving)

        val food = CutSimulator(ledger).simulateCategory(range, "food_delivery", 30)
        assertEquals(inr(6_001_00), food.spent)
        assertEquals(inr(600_00), food.monthlySaving)
        assertEquals(inr(0), CutSimulator(ledger).simulateCategory(range, "travel", 50).monthlySaving)
    }

    // ---- GoalEngine --------------------------------------------------------------------------

    private val trip = Goal(
        id = "goal-trip",
        name = "Trip",
        target = inr(60_000_00),
        targetDate = date("2027-06-11"),
        tracking = GoalTracking.VIRTUAL_ENVELOPE,
    )

    @Test
    fun `an envelope's saved amount is its contributions, its pace the last 90 days per month`() {
        val contributions = listOf(
            GoalContribution("c1", trip.id, date("2026-06-01"), inr(12_000_00)),
            GoalContribution("c2", trip.id, date("2026-10-01"), inr(6_000_00)),
            GoalContribution("c3", trip.id, date("2026-11-01"), inr(6_000_00)),
            GoalContribution("c4", trip.id, date("2026-12-01"), inr(6_000_00)),
            GoalContribution("other", "goal-car", date("2026-12-01"), inr(99_000_00)),
        )
        val progress = GoalEngine(snapshot(emptyList())).progress(trip, contributions, today)

        assertEquals(inr(30_000_00), progress.saved)
        assertEquals(inr(30_000_00), progress.remaining)
        assertEquals(0.5f, progress.fraction)
        // 30,000 over the 6 months to 11 Jun.
        assertEquals(inr(5_000_00), progress.requiredMonthly)
        // 18,000 in 90 days → 6,000 per 30 days → 150 days to go.
        assertEquals(inr(6_000_00), progress.monthlyPace)
        assertEquals(date("2027-05-10"), progress.projectedDate)
        assertEquals(GoalStatus.ON_TRACK, progress.status)
        assertEquals(4, progress.movements.size)
    }

    @Test
    fun `no recent contributions means no projected date, and a full envelope is done`() {
        val old = listOf(GoalContribution("c1", trip.id, date("2026-01-01"), inr(10_000_00)))
        val stalled = GoalEngine(snapshot(emptyList())).progress(trip, old, today)
        assertEquals(GoalStatus.NO_PACE, stalled.status)
        assertNull(stalled.projectedDate)

        val full = listOf(GoalContribution("c1", trip.id, date("2026-12-01"), inr(70_000_00)))
        val done = GoalEngine(snapshot(emptyList())).progress(trip, full, today)
        assertEquals(GoalStatus.DONE, done.status)
        assertEquals(inr(0), done.remaining)
        assertEquals(inr(0), done.requiredMonthly)
        assertEquals(1f, done.fraction)
    }

    @Test
    fun `a savings account goal follows the account's balance and inflow`() {
        val savings = instrument("save", InstrumentType.BANK_ACCOUNT)
        val ledger = LedgerSnapshot(
            ALL_INSTRUMENTS + savings,
            listOf(
                txn("open", "2026-09-01", savings, TxnKind.INTERNAL_TRANSFER, 10_000_00, direction = Direction.CREDIT)
                    .copy(balanceAfter = inr(10_000_00)),
                txn("in1", "2026-10-01", savings, TxnKind.INTERNAL_TRANSFER, 9_000_00, direction = Direction.CREDIT),
                txn("in2", "2026-11-01", savings, TxnKind.INTERNAL_TRANSFER, 9_000_00, direction = Direction.CREDIT),
                txn("out", "2026-11-15", savings, TxnKind.INTERNAL_TRANSFER, 3_000_00),
            ),
            emptyList(),
            homeCurrency = Currency.INR,
        )
        val goal = trip.copy(tracking = GoalTracking.SAVINGS_ACCOUNT, instrumentId = "save")
        val progress = GoalEngine(ledger).progress(goal, emptyList(), today)

        assertEquals(inr(25_000_00), progress.saved)
        // Net 15,000 in the 90 days (the opening credit is before them) → 5,000 a month.
        assertEquals(inr(5_000_00), progress.monthlyPace)
        assertEquals(GoalStatus.BEHIND, progress.status)
        assertEquals(4, progress.movements.size)

        val unknown = GoalEngine(ledger).progress(goal.copy(instrumentId = "missing"), emptyList(), today)
        assertEquals(GoalStatus.UNKNOWN, unknown.status)
        assertNull(unknown.saved)
    }

    @Test
    fun `what-if and purchase delay move the projected date`() {
        val contributions = listOf(GoalContribution("c1", trip.id, date("2026-12-01"), inr(9_000_00)))
        val engine = GoalEngine(snapshot(emptyList()))
        val progress = engine.progress(trip, contributions, today)
        // 9,000 in 90 days → 3,000 a month; 51,000 to go → 510 days.
        assertEquals(inr(3_000_00), progress.monthlyPace)
        assertEquals(date("2028-05-04"), progress.projectedDate)
        assertTrue(progress.daysLate!! > 0)

        // 3,000 more a month halves the time.
        assertEquals(date("2027-08-23"), engine.whatIf(progress, inr(3_000_00)))
        // 3,000 spent is a month's saving.
        assertEquals(30, engine.delayDays(progress, inr(3_000_00)))
    }

    @Test
    fun `the required monthly amount counts part months and rounds up`() {
        assertEquals(
            inr(3_334_00),
            GoalEngine.requiredMonthly(inr(10_000_00), date("2026-12-11"), date("2027-03-01")),
        )
        // A date already past: everything now.
        assertEquals(inr(10_000_00), GoalEngine.requiredMonthly(inr(10_000_00), today, date("2026-12-01")))
    }

    // ---- BudgetEngine ------------------------------------------------------------------------

    @Test
    fun `suggestions average the last three full months and round up tidily`() {
        val ledger = snapshot(
            listOf(
                txn("s1", "2026-09-05", ACCOUNT, TxnKind.PURCHASE, 4_000_00, category = "groceries"),
                txn("s2", "2026-10-05", ACCOUNT, TxnKind.PURCHASE, 4_100_00, category = "groceries"),
                txn("s3", "2026-11-05", ACCOUNT, TxnKind.PURCHASE, 5_040_00, category = "groceries"),
                txn("d1", "2026-11-09", ACCOUNT, TxnKind.PURCHASE, 250_00, category = "dining_out"),
                // This month and older months are left out.
                txn("now", "2026-12-02", ACCOUNT, TxnKind.PURCHASE, 99_000_00, category = "groceries"),
                txn("aug", "2026-08-30", ACCOUNT, TxnKind.PURCHASE, 99_000_00, category = "travel"),
            ),
        )
        val suggestions = BudgetEngine(ledger).suggestions(today)
        assertEquals(listOf("groceries", "dining_out"), suggestions.map { it.categoryId })
        assertEquals(inr(4_380_00), suggestions[0].monthlyAverage)
        assertEquals(inr(4_400_00), suggestions[0].suggested)
        // 250 ÷ 3 = 83.33 → 84.
        assertEquals(inr(84_00), suggestions[1].suggested)
    }

    @Test
    fun `tidy keeps two significant digits`() {
        assertEquals(inr(13_000_00), BudgetEngine.tidy(inr(12_345_00)))
        assertEquals(inr(87_00), BudgetEngine.tidy(inr(87_00)))
        assertEquals(Money(960, Currency.forCode("JPY")!!), BudgetEngine.tidy(Money(951, Currency.forCode("JPY")!!)))
    }

    @Test
    fun `pace compares spending with the share of the month gone`() {
        val ledger = snapshot(
            listOf(
                txn("n1", "2026-11-10", ACCOUNT, TxnKind.PURCHASE, 1_000_00, category = "dining_out"),
                txn("g1", "2026-12-02", ACCOUNT, TxnKind.PURCHASE, 1_000_00, category = "groceries"),
                txn("d1", "2026-12-03", ACCOUNT, TxnKind.PURCHASE, 2_500_00, category = "dining_out"),
                txn("f1", "2026-12-04", ACCOUNT, TxnKind.PURCHASE, 6_000_00, category = "fuel"),
            ),
        )
        val engine = BudgetEngine(ledger)
        // 11 of 31 days gone: 35%.
        val groceries = engine.pace(Budget("groceries", inr(5_000_00)), today)!!
        assertEquals(PaceStatus.ON_TRACK, groceries.status)
        assertEquals(inr(4_000_00), groceries.left)

        val dining = engine.pace(Budget("dining_out", inr(4_000_00)), today)!!
        assertEquals(PaceStatus.AT_RISK, dining.status)

        val fuel = engine.pace(Budget("fuel", inr(5_000_00)), today)!!
        assertEquals(PaceStatus.OVER, fuel.status)
        assertEquals(inr(-1_000_00), fuel.left)

        // Rollover adds last month's unspent 3,000.
        val rolled = engine.pace(Budget("dining_out", inr(4_000_00), rollover = true), today)!!
        assertEquals(inr(7_000_00), rolled.limit)
        assertEquals(PaceStatus.ON_TRACK, rolled.status)
    }

    @Test
    fun `on pay cycles a budget runs from payday to the day before the next`() {
        // Paid on the 25th; today is 11 Dec, so the cycle is 25 Nov to 24 Dec.
        val payday =
            Payday("acme", PaydayRule.DayOfMonth(25), inr(80_000_00), listOf(date("2026-10-25"), date("2026-11-25")))
        val ledger = snapshot(
            listOf(
                txn("o1", "2026-11-10", ACCOUNT, TxnKind.PURCHASE, 3_000_00, category = "dining_out"),
                txn("c1", "2026-11-26", ACCOUNT, TxnKind.PURCHASE, 1_500_00, category = "dining_out"),
                txn("c2", "2026-12-05", ACCOUNT, TxnKind.PURCHASE, 1_000_00, category = "dining_out"),
            ),
        )
        val pace = BudgetEngine(
            ledger,
        ).pace(Budget("dining_out", inr(4_000_00)), today, BudgetPeriods.payCycles(payday))!!

        assertEquals(DateRange(date("2026-11-25"), date("2026-12-24")), pace.month)
        assertTrue(pace.payCycle)
        assertEquals("the 10 Nov spend is last cycle's", inr(2_500_00), pace.spent)
        // 17 of 30 days gone.
        assertEquals(17f / 30, pace.elapsed, 0.0001f)
    }

    @Test
    fun `rollover on pay cycles carries what the cycle before left`() {
        val payday =
            Payday("acme", PaydayRule.DayOfMonth(25), inr(80_000_00), listOf(date("2026-10-25"), date("2026-11-25")))
        val ledger = snapshot(
            listOf(txn("o1", "2026-11-10", ACCOUNT, TxnKind.PURCHASE, 3_000_00, category = "dining_out")),
        )
        val budget = Budget("dining_out", inr(4_000_00), rollover = true)
        val pace = BudgetEngine(ledger).pace(budget, today, BudgetPeriods.payCycles(payday))!!
        // The cycle 25 Oct to 24 Nov spent 3,000 of 4,000.
        assertEquals(inr(5_000_00), pace.limit)
    }

    @Test
    fun `a salary paid early doesn't let the cycle before overlap this one`() {
        // Due on the 1st, paid on 29 Nov: today's cycle starts on the 29th.
        val payday =
            Payday("acme", PaydayRule.DayOfMonth(1), inr(80_000_00), listOf(date("2026-11-01"), date("2026-11-29")))
        val periods = BudgetPeriods.payCycles(payday)
        val current = periods.containing(date("2026-12-01"))
        assertEquals(date("2026-11-29"), current.start)
        assertTrue(date("2026-12-01") in current.start..current.endInclusive)
        val ledger = snapshot(
            listOf(txn("x", "2026-11-30", ACCOUNT, TxnKind.PURCHASE, 1_000_00, category = "dining_out")),
        )
        val pace = BudgetEngine(
            ledger,
        ).pace(Budget("dining_out", inr(4_000_00), rollover = true), date("2026-12-01"), periods)!!
        assertEquals("the 30 Nov spend counts once, in this cycle", inr(1_000_00), pace.spent)
        assertEquals(inr(8_000_00), pace.limit)
    }

    // ---- AffordabilityEngine -----------------------------------------------------------------

    private val safe = SafeToSpend.Available(
        today = today,
        payday = date("2026-12-31"),
        daysLeft = 20,
        balances = emptyList(),
        held = inr(40_000_00),
        cardBills = emptyList(),
        cardBillsTotal = inr(0),
        bills = emptyList(),
        billsTotal = inr(0),
        goalSavings = inr(0),
        buffer = inr(0),
        available = inr(20_000_00),
        perDay = inr(1_000_00),
    )

    @Test
    fun `money held comes out now`() {
        val check = AffordabilityEngine(snapshot(emptyList())).check(inr(5_000_00), safe)!!
        assertTrue(check.affordable)
        assertEquals(inr(15_000_00), check.availableAfter)
        assertEquals(inr(750_00), check.perDayAfter)

        val tooMuch = AffordabilityEngine(snapshot(emptyList())).check(inr(25_000_00), safe)!!
        assertFalse(tooMuch.affordable)
        assertEquals(inr(0), tooMuch.perDayAfter)
    }

    @Test
    fun `a card purchase counts only when its bill is due before payday`() {
        val engine = AffordabilityEngine(snapshot(emptyList()))
        // Statement on the 18th, due on the 5th: the bill falls due on 5 Jan, after payday.
        val lateCard = CARD.copy(dueDay = 5)
        val late = engine.check(inr(5_000_00), safe, PayMethod.CARD, lateCard)!!
        assertEquals(date("2027-01-05"), late.cardDueDate)
        assertEquals(inr(20_000_00), late.availableAfter)

        // Statement on the 12th, due on the 28th: due before payday.
        val soonCard = CARD.copy(statementDay = 12, dueDay = 28)
        val soon = engine.check(inr(5_000_00), safe, PayMethod.CARD, soonCard)!!
        assertEquals(date("2026-12-28"), soon.cardDueDate)
        assertEquals(inr(15_000_00), soon.availableAfter)

        // Unknown dates count, so the answer is never too rosy.
        assertEquals(inr(15_000_00), engine.check(inr(5_000_00), safe, PayMethod.CARD, CARD)!!.availableAfter)
    }

    @Test
    fun `an EMI counts one instalment, rounded up`() {
        val check = AffordabilityEngine(
            snapshot(emptyList()),
        ).check(inr(10_000_00), safe, PayMethod.EMI, emiMonths = 3)!!
        assertEquals(inr(3_334_00), check.emiMonthly)
        assertEquals(inr(16_666_00), check.availableAfter)
    }
}

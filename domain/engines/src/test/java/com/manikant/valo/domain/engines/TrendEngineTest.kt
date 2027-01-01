package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrendEngineTest {

    /** 12 January 2027, a Tuesday; the ledger's usual months are October to December 2026. */
    private val asOf = date("2027-01-12")

    private fun every(
        id: String,
        from: String,
        to: String,
        paise: Long,
        category: String = "groceries",
        merchant: String? = null,
        time: String = "12:00",
        on: (LocalDate) -> Boolean = { true },
    ): List<Transaction> {
        val start = date(from)
        val end = date(to)
        return generateSequence(start) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= end }.filter(on)
            .map { day ->
                txn(
                    "$id-$day",
                    "$day $time",
                    ACCOUNT,
                    TxnKind.PURCHASE,
                    paise,
                    category = category,
                    merchant = merchant,
                )
            }
            .toList()
    }

    private fun trends(vararg parts: List<Transaction>, on: LocalDate = asOf) =
        TrendEngine(snapshot(parts.toList().flatten())).trends(on)

    @Test
    fun `an empty ledger has no trends`() {
        val view = trends(emptyList())
        assertEquals(emptyList<Trend>(), view.trends)
        assertNull(view.pace)
        assertNull(view.rhythm)
    }

    @Test
    fun `without a complete month before this one nothing is a trend, but past weeks still add up`() {
        // Started on 5 December: December isn't covered from its first day, so nothing is usual yet.
        val view = trends(every("day", "2026-12-05", "2027-01-11", 5_000_00))
        assertEquals(emptyList<Trend>(), view.trends)
        assertNull(view.pace)
        assertEquals(emptyList<CategoryMove>(), view.categories)
        assertEquals(emptyList<PeriodTotal>(), view.monthly)
        assertEquals(
            listOf("2026-12-07", "2026-12-14", "2026-12-21", "2026-12-28", "2027-01-04"),
            view.weekly.map {
                "${it.range.start}"
            },
        )
        assertTrue(view.weekly.all { it.total == inr(35_000_00) })
    }

    @Test
    fun `pace compares this month so far with the usual spend by the same day`() {
        val view = trends(
            every("base", "2026-10-01", "2026-12-31", 1_000_00),
            every("jan", "2027-01-01", "2027-01-12", 1_200_00),
        )
        val pace = view.trends.single() as Trend.Pace
        assertEquals(12, pace.day)
        assertEquals(inr(14_400_00), pace.spent)
        assertEquals(inr(12_000_00), pace.usual)
        assertEquals(20, pace.percent)
        assertEquals(TrendDirection.MORE, pace.direction)

        val series = view.pace!!
        assertEquals(3, series.months)
        assertEquals(12, series.spent.size)
        assertEquals(31, series.usual.size)
        // On the 31st November has stopped at its 30-day total.
        assertEquals(inr((31_000_00 + 30_000_00 + 31_000_00L) / 3), series.usual[30])
        assertEquals(inr(30_000_00), series.low[30])
        assertEquals(inr(31_000_00), series.high[30])
        assertEquals(inr(14_400_00 + 1_200_00 * 19L), series.projected)
    }

    @Test
    fun `a small difference in pace, or the first week of a month, is not a trend`() {
        val base = every("base", "2026-10-01", "2026-12-31", 1_000_00)
        assertEquals(emptyList<Trend>(), trends(base, every("jan", "2027-01-01", "2027-01-12", 1_050_00)).trends)
        assertEquals(
            emptyList<Trend>(),
            trends(base, every("jan", "2027-01-01", "2027-01-06", 3_000_00), on = date("2027-01-06")).trends,
        )
    }

    @Test
    fun `a category well above its usual is a trend, scored above a smaller pace change`() {
        val view = trends(
            every("groc", "2026-10-01", "2027-01-12", 1_800_00),
            every("dine", "2026-10-01", "2026-12-31", 200_00, category = "dining_out"),
            every("dine-jan", "2027-01-01", "2027-01-12", 450_00, category = "dining_out"),
            // Three times its usual, but far too small a share of the spending to matter.
            every("fee", "2026-10-01", "2026-12-31", 10_00, category = "fees_interest"),
            every("fee-jan", "2027-01-01", "2027-01-12", 30_00, category = "fees_interest"),
        )
        val hot = view.hot as Trend.Category
        assertEquals(CategoryMove("dining_out", inr(5_400_00), inr(2_400_00), 125), hot.move)
        assertEquals(listOf(inr(2_400_00), inr(2_400_00), inr(2_400_00), inr(5_400_00)), hot.series.values)
        assertEquals(listOf(Trend.Category::class, Trend.Pace::class), view.trends.map { it::class })
        assertEquals(listOf("dining_out", "fees_interest", "groceries"), view.categories.map { it.categoryId })
        assertEquals(200, view.categories[1].percent)
    }

    @Test
    fun `a category seen in only one usual month, or not yet this month, is not a trend`() {
        val base = every("groc", "2026-10-01", "2027-01-12", 1_000_00)
        val once = listOf(
            txn("gift-nov", "2026-11-05", ACCOUNT, TxnKind.PURCHASE, 3_000_00, category = "gifts"),
            txn("gift-jan", "2027-01-05", ACCOUNT, TxnKind.PURCHASE, 3_000_00, category = "gifts"),
        )
        assertEquals(emptyList<Trend.Category>(), trends(base, once).trends.filterIsInstance<Trend.Category>())
        val notYet = every("trip", "2026-10-05", "2026-12-05", 3_000_00, category = "travel") { it.day == 5 }
        assertEquals(emptyList<Trend.Category>(), trends(base, notYet).trends.filterIsInstance<Trend.Category>())
    }

    @Test
    fun `regular payments and EMIs are left out of category changes`() {
        val base = every("groc", "2026-10-01", "2027-01-12", 1_000_00)
        val emi = listOf("2026-10-02", "2026-11-02", "2026-12-02")
            .map { txn("emi-$it", it, CARD, TxnKind.EMI, 5_000_00, category = "emi_loans") }
        val view = trends(base, emi)
        assertEquals(listOf("groceries"), view.categories.map { it.categoryId })
    }

    @Test
    fun `days in a row under a typical day are a streak, today left out`() {
        val view = trends(
            every("base", "2026-10-01", "2026-12-31", 1_000_00),
            every("jan", "2027-01-01", "2027-01-08", 1_000_00),
            every("quiet", "2027-01-09", "2027-01-11", 200_00),
        )
        val streak = view.trends.filterIsInstance<Trend.Streak>().single()
        assertEquals(3, streak.days)
        assertEquals(inr(600_00), streak.spent)
        assertEquals(inr(1_000_00), streak.typicalDay)
        assertEquals(7, streak.series.values.size)
        assertEquals(TrendDirection.LESS, streak.direction)
    }

    @Test
    fun `a few large payments don't turn ordinary days into a streak`() {
        // Rent-sized payments lift the mean day to about 4,200, but a typical day is still 1,000.
        val rent = listOf("2026-10-01", "2026-11-01", "2026-12-01")
            .map { txn("rent-$it", it, ACCOUNT, TxnKind.PURCHASE, 1_00_000_00, category = "rent") }
        val view = trends(every("base", "2026-10-01", "2027-01-11", 1_000_00), rent)
        assertEquals(emptyList<Trend.Streak>(), view.trends.filterIsInstance<Trend.Streak>())
    }

    @Test
    fun `early in a month the moves are about last month, with no trends from them`() {
        val view = trends(
            every("groc", "2026-09-01", "2027-01-03", 700_00),
            every("dine", "2026-09-01", "2026-11-30", 300_00, category = "dining_out"),
            every("dine-dec", "2026-12-01", "2026-12-31", 600_00, category = "dining_out"),
            on = date("2027-01-03"),
        )
        assertTrue(view.early)
        assertEquals(DateRange.month(2026, kotlinx.datetime.Month.DECEMBER), view.movesPeriod)
        val dining = view.categories.first()
        assertEquals("dining_out", dining.categoryId)
        assertEquals(inr(600_00 * 31), dining.now)
        // September to November, whole months: 300 a day over 30, 31 and 30 days.
        assertEquals(inr((9_000_00 + 9_300_00 + 9_000_00L) / 3), dining.usual)
        assertEquals(104, dining.percent)
        assertEquals(emptyList<Trend.Category>(), view.trends.filterIsInstance<Trend.Category>())
    }

    @Test
    fun `from the 7th the moves are about this month so far`() {
        val view = trends(every("base", "2026-10-01", "2027-01-12", 1_000_00))
        assertEquals(false, view.early)
        assertEquals(DateRange(date("2027-01-01"), asOf), view.movesPeriod)
    }

    @Test
    fun `weekends that cost far more than weekdays are a trend`() {
        val weekend: (LocalDate) -> Boolean = { it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY }
        val view = trends(
            every("wd", "2026-10-01", "2027-01-12", 1_000_00) { !weekend(it) },
            every("we", "2026-10-01", "2027-01-12", 2_500_00, on = weekend),
        )
        val trend = view.trends.filterIsInstance<Trend.Weekend>().single()
        assertEquals(25, trend.ratioTenths)
        assertEquals(inr(2_500_00), trend.weekendDaily)
        assertEquals(inr(1_000_00), trend.weekdayDaily)
        assertEquals(91, trend.days)
        assertEquals(List(5) { inr(1_000_00) } + List(2) { inr(2_500_00) }, trend.series.values)
        assertEquals(1.5, trend.score, 0.0)
    }

    @Test
    fun `the rhythm grid averages each weekday's slots, and after midnight counts as the night before`() {
        val view = trends(
            every("base", "2026-10-01", "2027-01-12", 1_000_00),
            listOf(
                txn("late-fri", "2027-01-08 23:30", ACCOUNT, TxnKind.PURCHASE, 1_300_00, category = "travel"),
                txn("after-midnight", "2027-01-09 01:00", ACCOUNT, TxnKind.PURCHASE, 1_300_00, category = "travel"),
            ),
        )
        val grid = view.rhythm!!
        assertEquals(DateRange(date("2026-10-13"), date("2027-01-11")), grid.range)
        val friday = grid.cells[DayOfWeek.FRIDAY.ordinal]
        // 13 Fridays in the 91 days.
        assertEquals(RhythmCell(inr(2_600_00 / 13), "travel"), friday[DaySlot.LATE.ordinal])
        assertEquals(
            RhythmCell(inr(1_000_00), "groceries"),
            grid.cells[DayOfWeek.MONDAY.ordinal][DaySlot.MIDDAY.ordinal],
        )
        assertEquals(inr(0), grid.cells[DayOfWeek.SATURDAY.ordinal][DaySlot.LATE.ordinal].average)
    }

    @Test
    fun `payees with the biggest change come first, named from the ledger`() {
        val view = trends(
            every("groc", "2026-10-01", "2027-01-12", 700_00),
            every("cafe", "2026-10-01", "2026-12-31", 300_00, category = "dining_out", merchant = "k-corner"),
            every("cafe-jan", "2027-01-01", "2027-01-12", 600_00, category = "dining_out", merchant = "k-corner"),
        )
        val cafe = view.payees.first()
        assertEquals("corner", cafe.payeeName)
        assertEquals("dining_out", cafe.categoryId)
        assertEquals(inr(3_600_00), cafe.change)
        assertEquals(12, cafe.payments)
    }

    @Test
    fun `a new regular payment and a confirmed price rise are trends`() {
        fun plan(vararg paise: Long) =
            listOf("2026-10-03", "2026-11-03", "2026-12-03", "2027-01-03").zip(paise.toList())
                .map { (on, amount) ->
                    txn(
                        "plan-$on",
                        on,
                        ACCOUNT,
                        TxnKind.PURCHASE,
                        amount,
                        category = "subscriptions",
                        merchant = "k-streamly",
                    )
                }
        val base = every("base", "2026-10-01", "2027-01-05", 1_000_00)

        val fresh = trends(base, plan(649_00, 649_00, 649_00, 649_00), on = date("2027-01-05"))
            .trends.filterIsInstance<Trend.Recurring>().single()
        assertEquals(inr(649_00), fresh.amount)
        assertNull(fresh.from)
        assertEquals(TrendDirection.NEUTRAL, fresh.direction)

        val rise = trends(base, plan(649_00, 649_00, 799_00, 799_00), on = date("2027-01-05"))
            .trends.filterIsInstance<Trend.Recurring>().single()
        assertEquals(inr(649_00), rise.from)
        assertEquals(inr(799_00), rise.amount)
        assertEquals(TrendDirection.MORE, rise.direction)
    }

    @Test
    fun `the last complete months are totalled oldest first`() {
        val view = trends(every("base", "2026-10-01", "2027-01-12", 1_000_00))
        assertEquals(listOf(inr(31_000_00), inr(30_000_00), inr(31_000_00)), view.monthly.map { it.total })
        assertEquals(13, view.weekly.size)
        assertEquals(date("2027-01-04"), view.weekly.last().range.start)
    }
}

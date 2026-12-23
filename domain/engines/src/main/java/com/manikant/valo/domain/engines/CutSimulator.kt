package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import java.math.BigDecimal
import java.math.RoundingMode

/** What cutting some spending by [percent] would save. */
data class Cut(
    val range: DateRange,
    /** What was spent in [range], in the home currency. */
    val spent: Money,
    val percent: Long,
    /** The saving per 30 days, rounded down to whole units so it never overstates. */
    val monthlySaving: Money,
)

/**
 * `simulate_cut` (PROJECT §7, APP_SPEC P-03's what-if): what cutting spending by a share saves a
 * month, from what was spent in a recent range (the last 90 days by default), spread over 30-day
 * months. The assistant's tool and the goal screens both ask this engine, so they always agree.
 */
class CutSimulator(private val snapshot: LedgerSnapshot) {

    /** Cutting everything [snapshot] spent in [range] (filter the snapshot first to cut only some of it). */
    fun simulate(range: DateRange, percent: Long): Cut = cut(range, SpendEngine(snapshot).spent(range).total, percent)

    /** Cutting one category's spending in [range]. */
    fun simulateCategory(range: DateRange, categoryId: String, percent: Long): Cut {
        val spent = SpendEngine(snapshot).spent(range).byCategory[categoryId] ?: snapshot.zero()
        return cut(range, maxOf(spent, snapshot.zero()), percent)
    }

    private fun cut(range: DateRange, spent: Money, percent: Long): Cut {
        require(percent in 0..PERCENT) { "a cut is 0 to 100%: $percent" }
        val perMajor = BigDecimal.valueOf(spent.currency.minorPerMajor)
        val monthlyMinor = BigDecimal.valueOf(spent.minor)
            .multiply(BigDecimal.valueOf(percent * DAYS_PER_MONTH))
            .divide(BigDecimal.valueOf(PERCENT * range.days), 0, RoundingMode.DOWN)
        val whole = monthlyMinor.divide(perMajor, 0, RoundingMode.DOWN).multiply(perMajor).toLong()
        return Cut(range, spent, percent, Money(whole, spent.currency))
    }

    companion object {
        const val PERCENT = 100L

        /** A month, for monthly amounts worked out from a range of days. */
        const val DAYS_PER_MONTH = 30L

        /** The last 90 days up to [today], both included: what cuts are measured on. */
        fun lastNinetyDays(today: LocalDate): DateRange = DateRange(today.minus(NINETY - 1, DateTimeUnit.DAY), today)

        private const val NINETY = 90
    }
}

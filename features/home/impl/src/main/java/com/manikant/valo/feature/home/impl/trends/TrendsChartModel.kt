package com.manikant.valo.feature.home.impl.trends

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.PeriodTotal
import com.manikant.valo.domain.engines.TrendsView
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlin.math.roundToInt

/** The spans the Trends page's main chart can show. */
internal enum class TrendRange(val label: String) {
    /** This month day by day: running spend against the usual range. */
    MONTH("1M"),

    /** The last 13 complete weeks. */
    THREE_MONTHS("3M"),

    /** The last 6 complete months. */
    SIX_MONTHS("6M"),

    /** The last 12 complete months. */
    YEAR("1Y"),
}

/**
 * What the main chart draws for one [range]. [values] are the real points, [reference] the usual
 * line over the whole [periods] span (the month's usual running total, or the average). For the
 * month, [low] and [high] are the usual range and [projection] carries on from the last value to
 * the month's end at this month's rate; [periods] are the chart's days, weeks or months.
 */
internal data class TrendsChart(
    val range: TrendRange,
    val values: List<Money>,
    val reference: List<Money>,
    val periods: List<DateRange>,
    val low: List<Money>? = null,
    val high: List<Money>? = null,
    val projection: List<Money>? = null,
    /** Too early in the month to compare it with a usual one: no "vs usual" and no projection. */
    val early: Boolean = false,
) {
    val length: Int get() = periods.size

    /** Where the chart opens: the latest real value. */
    val latest: Int get() = values.lastIndex

    /** The projection's first point is the latest value; it carries on from there. */
    fun isProjected(index: Int): Boolean = index > latest

    fun valueAt(index: Int): Money = if (isProjected(index)) projection!![index - latest] else values[index]

    /** How far [index]'s value is from the usual line, in whole percent; `null` when nothing is usual there. */
    fun percentAt(index: Int): Int? {
        if (early) return null
        val usual = reference[index].minor
        return if (usual <= 0L) null else ((valueAt(index).minor - usual) * PERCENT / usual.toDouble()).roundToInt()
    }

    /** The top of the chart: a round number above everything drawn. */
    val top: Long
        get() {
            val all = values + reference + high.orEmpty() + projection.orEmpty()
            val max = all.maxOfOrNull { it.minor } ?: 0L
            val step = niceStep(max)
            return ((max * HEADROOM).toLong() / step + 1) * step
        }

    /** The usual month's total (the month chart) or the average (the others). */
    val usualTotal: Money get() = reference.last()

    /** The index of the highest real value. */
    val peak: Int get() = values.indices.maxBy { values[it].minor }

    private fun niceStep(max: Long): Long {
        var step = 1L
        while (step * STEPS_PER_TOP < max) step *= STEP_GROWTH
        return step
    }

    private companion object {
        const val PERCENT = 100
        const val HEADROOM = 1.08
        const val STEPS_PER_TOP = 10
        const val STEP_GROWTH = 10L
    }
}

/**
 * The chart for [range], or `null` when there is too little for it (no complete month yet for the
 * month chart, fewer than two weeks or months for the others).
 */
internal fun TrendsView.chart(range: TrendRange): TrendsChart? = when (range) {
    TrendRange.MONTH -> pace?.let { pace ->
        val days = (0 until pace.month.days).map { DateRange.day(pace.month.start.plus(it, DateTimeUnit.DAY)) }
        val last = pace.spent.last()
        val left = pace.month.days - pace.spent.size
        val projection = (0..left).map { step ->
            Money(last.minor + (pace.projected.minor - last.minor) * step / maxOf(left, 1), last.currency)
        }
        TrendsChart(
            range,
            pace.spent,
            pace.usual,
            days,
            pace.low,
            pace.high,
            projection.takeIf { left > 0 && !early },
            early,
        )
    }

    TrendRange.THREE_MONTHS -> totals(range, weekly)

    TrendRange.SIX_MONTHS -> totals(range, monthly.takeLast(SIX))

    TrendRange.YEAR -> totals(range, monthly.takeLast(TWELVE))
}

private fun totals(range: TrendRange, periods: List<PeriodTotal>): TrendsChart? {
    if (periods.size < 2) return null
    val values = periods.map { it.total }
    val currency = values.first().currency
    val average = Money(values.sumOf { it.minor } / values.size, currency)
    return TrendsChart(range, values, List(values.size) { average }, periods.map { it.range })
}

private const val SIX = 6
private const val TWELVE = 12

package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/** Which way a trend moves the user's spending: more than usual, less, or neither (a new bill). */
enum class TrendDirection { MORE, LESS, NEUTRAL }

/**
 * The numbers behind a trend's small chart: [values] in order, against [reference] (the usual line)
 * of the same length or longer. A pace chart's [values] stop at today while [reference] runs to the
 * month's end, so [length] is the number of points the chart spans.
 */
data class TrendSeries(val values: List<Money>, val reference: List<Money>) {
    val length: Int get() = maxOf(values.size, reference.size)
}

/**
 * One thing that stands out in the user's spending (Home's Trends card, the Trends page). Each
 * carries a [score]: how much it stands out, comparable across kinds, so the highest is the day's
 * hot trend. Amounts are in the home currency.
 */
sealed interface Trend {
    val direction: TrendDirection
    val score: Double
    val series: TrendSeries

    /**
     * This month so far against the usual spend by the same day of the month. [percent] is how far
     * above (positive) or below (negative) it is, rounded.
     */
    data class Pace(
        val day: Int,
        val spent: Money,
        val usual: Money,
        val percent: Int,
        override val series: TrendSeries,
        override val score: Double,
    ) : Trend {
        override val direction get() = if (percent >= 0) TrendDirection.MORE else TrendDirection.LESS
    }

    /** One category this month so far against the usual spend there by the same day. */
    data class Category(val move: CategoryMove, override val series: TrendSeries, override val score: Double) : Trend {
        override val direction get() = if (move.percent >= 0) TrendDirection.MORE else TrendDirection.LESS
    }

    /** A Saturday or Sunday costs [ratioTenths]/10 times a weekday, on average over [days] days. */
    data class Weekend(
        val weekendDaily: Money,
        val weekdayDaily: Money,
        val ratioTenths: Int,
        val days: Int,
        override val series: TrendSeries,
        override val score: Double,
    ) : Trend {
        override val direction get() = TrendDirection.MORE
    }

    /** The last [days] days (today left out, as it isn't over) each cost less than [typicalDay], the median day. */
    data class Streak(
        val days: Int,
        val spent: Money,
        val typicalDay: Money,
        override val series: TrendSeries,
        override val score: Double,
    ) : Trend {
        override val direction get() = TrendDirection.LESS
    }

    /** A regular payment Valo found in the last week: a new bill, or an old one whose price went up. */
    data class Recurring(
        val payeeName: String,
        val amount: Money,
        val on: LocalDate,
        /** The old price when it went up; `null` for a new regular payment. */
        val from: Money?,
        override val series: TrendSeries,
        override val score: Double,
    ) : Trend {
        override val direction get() = if (from == null) TrendDirection.NEUTRAL else TrendDirection.MORE
    }
}

/** A category's spend so far this month against its usual spend by the same day. */
data class CategoryMove(val categoryId: String, val now: Money, val usual: Money, val percent: Int)

/** A payee's spend so far this month against its usual spend by the same day, and how many payments. */
data class PayeeMove(
    val payeeKey: String,
    val payeeName: String,
    val categoryId: String,
    val now: Money,
    val usual: Money,
    val payments: Int,
) {
    val change: Money get() = now - usual
}

/**
 * Running spend through the month: [spent] has one running total per day so far (day 1 first),
 * [usual], [low] and [high] one per day of the whole month: the average, smallest and largest
 * running total by that day over the [months] complete months before. [projected] is where the
 * month ends if the rest goes at this month's daily rate.
 */
data class PaceSeries(
    val month: DateRange,
    val spent: List<Money>,
    val usual: List<Money>,
    val low: List<Money>,
    val high: List<Money>,
    val projected: Money,
    val months: Int,
)

/** What was spent in one week or month. */
data class PeriodTotal(val range: DateRange, val total: Money)

/** Times of day the rhythm grid splits a day into, by the local hour a payment was made. */
enum class DaySlot(val fromHour: Int) {
    MORNING(MORNING_HOUR),
    MIDDAY(MIDDAY_HOUR),
    AFTERNOON(AFTERNOON_HOUR),
    EVENING(EVENING_HOUR),
    LATE(LATE_HOUR),
}

private const val MORNING_HOUR = 6
private const val MIDDAY_HOUR = 10
private const val AFTERNOON_HOUR = 14
private const val EVENING_HOUR = 18
private const val LATE_HOUR = 22

/**
 * Average spend by weekday (Monday first) and [DaySlot] over [range]: each cell is what that slot
 * cost on an average such weekday, with the category that took most of it. A payment before 6 am
 * counts as the night before's [DaySlot.LATE].
 */
data class RhythmGrid(val range: DateRange, val cells: List<List<RhythmCell>>)

data class RhythmCell(val average: Money, val topCategoryId: String?)

/**
 * Everything the Trends page shows on [asOf]. [trends] is highest score first, so the first one is
 * Home's hot trend; it is empty until the ledger has a complete month before this one.
 */
data class TrendsView(
    val asOf: LocalDate,
    val trends: List<Trend>,
    val pace: PaceSeries?,
    /** The last complete weeks, Monday to Sunday, oldest first. */
    val weekly: List<PeriodTotal>,
    /** The last complete months, oldest first. */
    val monthly: List<PeriodTotal>,
    /** Categories this month so far, biggest change first. */
    val categories: List<CategoryMove>,
    /** Payees with the biggest change this month so far, up or down. */
    val payees: List<PayeeMove>,
    val rhythm: RhythmGrid?,
    /**
     * Too early in the month to compare this month with a usual one (before
     * [TrendEngine.MIN_DAY]): the page leaves out the month's projection and [categories] and
     * [payees] are about [movesPeriod], the last complete month.
     */
    val early: Boolean = false,
    /** What [categories] and [payees] describe: this month so far, or last month when [early]. */
    val movesPeriod: DateRange? = null,
) {
    val hot: Trend? get() = trends.firstOrNull()
}

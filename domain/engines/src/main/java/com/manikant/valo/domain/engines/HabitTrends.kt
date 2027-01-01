package com.manikant.valo.domain.engines

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt

/**
 * The habits part of [TrendEngine]: when in the week and day the money goes ([RhythmGrid]), whether
 * weekends cost far more than weekdays, and a run of quiet days. All read [range], the recent days
 * before today ([recentRange]), except the streak, which counts back from yesterday.
 */
internal class HabitTrends(private val spends: TrendSpends, private val snapshot: LedgerSnapshot) {

    fun rhythm(range: DateRange): RhythmGrid {
        val weekdays = daysOf(range).groupingBy { it.dayOfWeek }.eachCount()
        val slots = spends.all.filter { it.amount.minor > 0 }.mapNotNull { spend ->
            val time = spend.txn.occurredAt.toLocalDateTime(snapshot.zone)
            val late = time.hour < DaySlot.MORNING.fromHour
            val day = if (late) time.date.minus(1, DateTimeUnit.DAY) else time.date
            val slot = if (late) DaySlot.LATE else DaySlot.entries.last { time.hour >= it.fromHour }
            Triple(day.dayOfWeek, slot, spend).takeIf { day in range }
        }.groupBy({ it.first to it.second }, { it.third })
        val cells = DayOfWeek.entries.map { weekday ->
            DaySlot.entries.map { slot ->
                val items = slots[weekday to slot].orEmpty()
                val count = weekdays[weekday] ?: 0
                RhythmCell(
                    average = spends.money(if (count == 0) 0 else items.sumOf { it.amount.minor } / count),
                    topCategoryId = items.groupBy(spends::categoryOf)
                        .maxByOrNull { (_, list) -> list.sumOf { it.amount.minor } }?.key,
                )
            }
        }
        return RhythmGrid(range, cells)
    }

    /** Weekend days costing at least 1.5 times a weekday, with [MIN_WEEKEND_DAYS] and [MIN_WEEKDAYS] of each. */
    fun weekend(range: DateRange): Trend? {
        val days = daysOf(range)
        val (weekend, weekday) = days.partition {
            it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY
        }
        val daily = spends.dailyTotals(range)
        val average = { list: List<LocalDate> ->
            if (list.isEmpty()) 0L else list.sumOf { daily[it] ?: 0L } / list.size
        }
        val weekendDaily = average(weekend)
        val weekdayDaily = average(weekday)
        val enough = weekend.size >= MIN_WEEKEND_DAYS && weekday.size >= MIN_WEEKDAYS && weekdayDaily > 0L
        val ratioTenths = if (enough) (weekendDaily * TENTHS.toDouble() / weekdayDaily).roundToInt() else 0
        if (ratioTenths < WEEKEND_MIN_TENTHS) return null
        val byWeekday = DayOfWeek.entries.map { dow -> spends.money(average(days.filter { it.dayOfWeek == dow })) }
        return Trend.Weekend(
            weekendDaily = spends.money(weekendDaily),
            weekdayDaily = spends.money(weekdayDaily),
            ratioTenths = ratioTenths,
            days = range.days,
            series = TrendSeries(byWeekday, List(byWeekday.size) { spends.money(weekdayDaily) }),
            score = (ratioTenths - TENTHS) / TENTHS.toDouble(),
        )
    }

    /**
     * At least [MIN_STREAK] days in a row before [asOf] that each cost less than a typical day: the
     * median day over [baseline], days with no spending included. A median, not a mean, because a
     * few large payments pull the mean up until almost every ordinary day is "under" it.
     */
    fun streak(asOf: LocalDate, baseline: List<DateRange>, first: LocalDate): Trend? {
        val typical = typicalDay(baseline)
        val yesterday = asOf.minus(1, DateTimeUnit.DAY)
        val daily = spends.dailyTotals(DateRange(minOf(first, yesterday), yesterday))
        val spentOn = { back: Int -> daily[yesterday.minus(back, DateTimeUnit.DAY)] ?: 0L }
        val days = if (typical <= 0L) {
            0
        } else {
            (0 until MAX_STREAK).takeWhile { back ->
                yesterday.minus(back, DateTimeUnit.DAY) >= first && spentOn(back) < typical
            }.size
        }
        if (days < MIN_STREAK) return null
        val week = (SPARK_DAYS - 1 downTo 0).map { spends.money(spentOn(it)) }
        return Trend.Streak(
            days = days,
            spent = spends.money((0 until days).sumOf(spentOn)),
            typicalDay = spends.money(typical),
            series = TrendSeries(week, List(week.size) { spends.money(typical) }),
            score = minOf(days * STREAK_SCORE_PER_DAY, STREAK_SCORE_CAP),
        )
    }

    /** The median day's spending over [baseline], counting days with none. */
    private fun typicalDay(baseline: List<DateRange>): Long {
        val totals = baseline.flatMap { month ->
            val daily = spends.dailyTotals(month)
            daysOf(month).map { daily[it] ?: 0L }
        }.sorted()
        return if (totals.isEmpty()) 0L else totals[totals.size / 2]
    }

    companion object {
        const val RHYTHM_DAYS = 91
        const val MIN_RHYTHM_DAYS = 28
        const val MIN_WEEKEND_DAYS = 8
        const val MIN_WEEKDAYS = 20
        const val WEEKEND_MIN_TENTHS = 15
        const val MIN_STREAK = 3
        const val MAX_STREAK = 30

        private const val TENTHS = 10
        private const val SPARK_DAYS = 7
        private const val STREAK_SCORE_PER_DAY = 0.5
        private const val STREAK_SCORE_CAP = 3.5

        /**
         * The last [RHYTHM_DAYS] days before [asOf], from the ledger's [first] day; `null` when that is
         * under [MIN_RHYTHM_DAYS] days.
         */
        fun recentRange(asOf: LocalDate, first: LocalDate): DateRange? {
            val end = asOf.minus(1, DateTimeUnit.DAY)
            val start = maxOf(asOf.minus(RHYTHM_DAYS, DateTimeUnit.DAY), first)
            return DateRange(start, maxOf(start, end)).takeIf { end >= start && it.days >= MIN_RHYTHM_DAYS }
        }
    }
}

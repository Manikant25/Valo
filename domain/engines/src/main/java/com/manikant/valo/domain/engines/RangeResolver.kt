package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** The `range` enum of the tools (PROJECT §7), with the names the model writes. */
enum class NamedRange(val wire: String) {
    TODAY("today"),
    YESTERDAY("yesterday"),
    THIS_WEEK("this_week"),
    LAST_WEEK("last_week"),
    THIS_MONTH("this_month"),
    LAST_MONTH("last_month"),
    LAST_30_DAYS("last_30_days"),
    LAST_90_DAYS("last_90_days"),
    THIS_YEAR("this_year"),
    SINCE_PAYDAY("since_payday"),
    THIS_CARD_CYCLE("this_card_cycle"),
    ;

    companion object {
        fun fromWire(wire: String): NamedRange? = entries.firstOrNull { it.wire == wire }
    }
}

/** A range as asked for, before it becomes dates. */
sealed interface RangeSpec {
    data class Named(val range: NamedRange) : RangeSpec

    data class CalendarMonth(val year: Int, val month: Month) : RangeSpec

    /** The last [days] days, today included. */
    data class LastDays(val days: Int) : RangeSpec {
        init {
            require(days > 0) { "days must be positive, was $days" }
        }
    }

    data class Custom(val start: LocalDate, val endInclusive: LocalDate) : RangeSpec {
        init {
            require(start <= endInclusive) { "range ends before it starts: $start..$endInclusive" }
        }
    }

    /**
     * The last [count] [unit]s up to and including today, rolling: "the last 6 months" on 26 December
     * starts on 27 June. A week is 7 days.
     */
    data class Last(val count: Int, val unit: PeriodUnit) : RangeSpec {
        init {
            require(count > 0) { "count must be positive, was $count" }
        }
    }

    /** A calendar quarter, 1 to 4: Q1 is January to March. */
    data class Quarter(val year: Int, val quarter: Int) : RangeSpec {
        init {
            require(quarter in 1..QUARTERS) { "quarter must be 1 to 4, was $quarter" }
        }
    }

    data class Year(val year: Int) : RangeSpec

    /** The financial year that starts in [startYear], on the region's first month of it ([RangeResolver]). */
    data class FinancialYear(val startYear: Int) : RangeSpec

    private companion object {
        const val QUARTERS = 4
    }
}

/** The unit of a [RangeSpec.Last]. */
enum class PeriodUnit(val wire: String) {
    DAY("day"),
    WEEK("week"),
    MONTH("month"),
    YEAR("year"),
    ;

    companion object {
        fun fromWire(wire: String): PeriodUnit? = entries.firstOrNull { it.wire == wire }
    }
}

/**
 * Turns ranges into dates with the device clock and time zone; the model never writes dates.
 * Weeks start on Monday. A range that runs to "now" ends today. Calendar months, quarters and
 * years are whole: a caller that reads the past cuts them at today. A financial year starts on
 * the first of [financialYearStart], which comes from the region (April in India, January where
 * the financial year is the calendar year), never from a default the core assumes.
 *
 * - `since_payday`: from the payday that started the current pay period ([Payday.lastOnOrBefore])
 *   to today; `null` without a detected payday.
 * - `this_card_cycle`: from the day after the card's last statement to today. The statement date
 *   comes from the latest [CardCycle] on or before today, else from the card's statement day.
 *   Without a [card], the one card or BNPL account the user has; with several, the earliest
 *   current cycle, so the range covers every card's current cycle. `null` when no card has a
 *   statement day.
 */
class RangeResolver(
    private val clock: Clock = Clock.System,
    private val zone: TimeZone = TimeZone.of("Asia/Kolkata"),
    private val financialYearStart: Month = Month.JANUARY,
) {
    fun today(): LocalDate = clock.todayIn(zone)

    fun resolve(
        spec: RangeSpec,
        payday: Payday? = null,
        cards: List<Instrument> = emptyList(),
        cycles: List<CardCycle> = emptyList(),
        card: String? = null,
    ): DateRange? {
        val today = today()
        return when (spec) {
            is RangeSpec.CalendarMonth -> DateRange.month(spec.year, spec.month)

            is RangeSpec.LastDays -> DateRange(today.minus(spec.days - 1, DateTimeUnit.DAY), today)

            is RangeSpec.Custom -> DateRange(spec.start, spec.endInclusive)

            is RangeSpec.Named -> named(spec.range, today, payday, cards, cycles, card)

            is RangeSpec.Last -> DateRange(last(today, spec), today)

            is RangeSpec.Quarter -> quarter(spec)

            is RangeSpec.Year -> LocalDate(spec.year, Month.JANUARY, 1).let { DateRange(it, yearAfter(it)) }

            is RangeSpec.FinancialYear -> LocalDate(spec.startYear, financialYearStart, 1).let {
                DateRange(it, yearAfter(it))
            }
        }
    }

    /** The financial year today is in: the one that started on or before today. */
    fun currentFinancialYear(): Int = today().let { if (it.month >= financialYearStart) it.year else it.year - 1 }

    private fun quarter(spec: RangeSpec.Quarter): DateRange {
        val first = LocalDate(spec.year, Month.entries[(spec.quarter - 1) * MONTHS_IN_QUARTER], 1)
        return DateRange(first, first.plus(MONTHS_IN_QUARTER, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY))
    }

    private fun yearAfter(first: LocalDate): LocalDate = first.plus(1, DateTimeUnit.YEAR).minus(1, DateTimeUnit.DAY)

    /** The first day of the last [RangeSpec.Last.count] units: the same day that many units back, plus one. */
    private fun last(today: LocalDate, spec: RangeSpec.Last): LocalDate = when (spec.unit) {
        PeriodUnit.DAY -> today.minus(spec.count - 1, DateTimeUnit.DAY)
        PeriodUnit.WEEK -> today.minus(spec.count * DAYS_IN_WEEK - 1, DateTimeUnit.DAY)
        PeriodUnit.MONTH -> today.minus(spec.count, DateTimeUnit.MONTH).plus(1, DateTimeUnit.DAY)
        PeriodUnit.YEAR -> today.minus(spec.count, DateTimeUnit.YEAR).plus(1, DateTimeUnit.DAY)
    }

    private fun named(
        range: NamedRange,
        today: LocalDate,
        payday: Payday?,
        cards: List<Instrument>,
        cycles: List<CardCycle>,
        card: String?,
    ): DateRange? = when (range) {
        NamedRange.SINCE_PAYDAY -> payday?.let { DateRange(it.lastOnOrBefore(today), today) }
        NamedRange.THIS_CARD_CYCLE -> cardCycleStart(today, cards, cycles, card)?.let { DateRange(it, today) }
        else -> calendar(range, today)
    }

    /** Ranges that depend on the calendar alone. */
    private fun calendar(range: NamedRange, today: LocalDate): DateRange = when (range) {
        NamedRange.TODAY -> DateRange.day(today)

        NamedRange.YESTERDAY -> DateRange.day(today.minus(1, DateTimeUnit.DAY))

        NamedRange.THIS_WEEK -> DateRange(monday(today), today)

        NamedRange.LAST_WEEK -> monday(today).minus(1, DateTimeUnit.WEEK).let {
            DateRange(it, it.plus(DAYS_IN_WEEK - 1, DateTimeUnit.DAY))
        }

        NamedRange.THIS_MONTH -> DateRange(LocalDate(today.year, today.month, 1), today)

        NamedRange.LAST_MONTH -> today.minus(1, DateTimeUnit.MONTH).let { DateRange.month(it.year, it.month) }

        NamedRange.LAST_30_DAYS -> DateRange(today.minus(LAST_30 - 1, DateTimeUnit.DAY), today)

        NamedRange.LAST_90_DAYS -> DateRange(today.minus(LAST_90 - 1, DateTimeUnit.DAY), today)

        NamedRange.THIS_YEAR -> DateRange(LocalDate(today.year, Month.JANUARY, 1), today)

        NamedRange.SINCE_PAYDAY, NamedRange.THIS_CARD_CYCLE -> error("$range depends on more than the calendar")
    }

    private fun monday(date: LocalDate): LocalDate =
        date.minus(date.dayOfWeek.ordinal - DayOfWeek.MONDAY.ordinal, DateTimeUnit.DAY)

    private fun cardCycleStart(
        today: LocalDate,
        cards: List<Instrument>,
        cycles: List<CardCycle>,
        card: String?,
    ): LocalDate? {
        val chosen = if (card != null) cards.filter { it.id == card } else cards
        return chosen.mapNotNull { instrument -> lastStatement(today, instrument, cycles) }
            .minOrNull()
            ?.plus(1, DateTimeUnit.DAY)
    }

    /** The card's latest statement date before today: a cycle runs up to and including its statement date. */
    private fun lastStatement(today: LocalDate, card: Instrument, cycles: List<CardCycle>): LocalDate? {
        val fromCycles = cycles.filter {
            it.instrumentId == card.id && it.statementDate < today
        }.maxOfOrNull { it.statementDate }
        val day = card.statementDay ?: return fromCycles
        val thisMonth = LocalDate(today.year, today.month, minOf(day, DateRange.lastDayOfMonth(today).day))
        val scheduled = if (thisMonth < today) {
            thisMonth
        } else {
            val previous = today.minus(1, DateTimeUnit.MONTH)
            LocalDate(previous.year, previous.month, minOf(day, DateRange.lastDayOfMonth(previous).day))
        }
        return listOfNotNull(fromCycles, scheduled).max()
    }

    private companion object {
        const val DAYS_IN_WEEK = 7
        const val MONTHS_IN_QUARTER = 3
        const val LAST_30 = 30
        const val LAST_90 = 90
    }
}

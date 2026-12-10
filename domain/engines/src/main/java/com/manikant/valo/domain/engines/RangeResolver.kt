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

    data class Custom(val start: LocalDate, val endInclusive: LocalDate) : RangeSpec
}

/**
 * Turns ranges into dates with the device clock and time zone; the model never writes dates.
 * Weeks start on Monday. A range that runs to "now" ends today.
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
        }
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
        const val LAST_30 = 30
        const val LAST_90 = 90
    }
}

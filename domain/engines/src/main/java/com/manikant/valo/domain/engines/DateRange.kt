package com.manikant.valo.domain.engines

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Whole days from [start] to [endInclusive], both included, in the user's time zone. */
data class DateRange(val start: LocalDate, val endInclusive: LocalDate) {
    init {
        require(start <= endInclusive) { "range ends before it starts: $start..$endInclusive" }
    }

    operator fun contains(date: LocalDate): Boolean = date in start..endInclusive

    val days: Int get() = start.daysUntil(endInclusive) + 1

    /** The day after the range: a balance "at the end of the range" is the balance at the start of this day. */
    val dayAfter: LocalDate get() = endInclusive.plus(1, DateTimeUnit.DAY)

    override fun toString(): String = "$start..$endInclusive"

    companion object {
        fun month(year: Int, month: Month): DateRange {
            val first = LocalDate(year, month, 1)
            return DateRange(first, lastDayOfMonth(first))
        }

        fun day(date: LocalDate): DateRange = DateRange(date, date)

        internal fun lastDayOfMonth(date: LocalDate): LocalDate =
            LocalDate(date.year, date.month, 1).plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)
    }
}

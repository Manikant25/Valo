package com.manikant.valo.feature.debug.impl.ui

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.YearMonth
import kotlinx.datetime.format
import kotlinx.datetime.format.MonthNames
import kotlinx.datetime.format.char
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

// Dates and times as the debug screens print them: "02 Jan 2026, 10:04", in the phone's zone.

private val DATE = LocalDate.Format {
    day()
    char(' ')
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    year()
}

private val DATE_TIME = LocalDateTime.Format {
    date(DATE)
    chars(", ")
    hour()
    char(':')
    minute()
}

private val MONTH = YearMonth.Format {
    monthName(MonthNames.ENGLISH_ABBREVIATED)
    char(' ')
    year()
}

internal fun Instant.display(zone: TimeZone = TimeZone.currentSystemDefault()): String =
    toLocalDateTime(zone).format(DATE_TIME)

internal fun LocalDate.display(): String = format(DATE)

internal fun YearMonth.display(): String = format(MONTH)

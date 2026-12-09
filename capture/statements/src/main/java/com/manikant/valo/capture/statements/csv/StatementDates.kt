package com.manikant.valo.capture.statements.csv

import kotlinx.datetime.LocalDate

/**
 * Reads the dates Indian bank and card statements use. Day first, as in India, except a leading
 * four-digit year (ISO and `yyyy/MM/dd`):
 * `05/01/2026`, `5-1-26`, `05.01.2026`, `05-Jan-2026`, `05 Jan 26`, `5 January 2026`,
 * `2026-01-05`, each optionally followed by a time (`05/01/2026 14:32:10`, `05/01/2026 02:32 PM`).
 * Two-digit years are 20xx. Returns `null` for anything else, including impossible dates.
 */
internal object StatementDates {

    fun parse(text: String): LocalDate? {
        val date = TIME_SUFFIX.replace(text.trim(), "")
        val parts = date.split(SEPARATORS).filter { it.isNotEmpty() }
        if (parts.size != DATE_PARTS) return null
        val (first, second, third) = parts
        return if (first.length == FULL_YEAR_DIGITS && first.all(Char::isDigit)) {
            build(year = year(first), month = month(second), day = number(third))
        } else {
            build(year = year(third), month = month(second), day = number(first))
        }
    }

    private fun build(year: Int?, month: Int?, day: Int?): LocalDate? {
        if (year == null || month == null || day == null) return null
        return runCatching { LocalDate(year, month, day) }.getOrNull()
    }

    private fun number(text: String): Int? = text.takeIf { it.length <= 2 && it.all(Char::isDigit) }?.toInt()

    private fun year(text: String): Int? = when {
        !text.all(Char::isDigit) -> null
        text.length == 2 -> CENTURY + text.toInt()
        text.length == FULL_YEAR_DIGITS -> text.toInt()
        else -> null
    }

    private fun month(text: String): Int? = number(text)?.takeIf { it in 1..MONTHS.size }
        ?: MONTHS.indexOfFirst { text.length >= MONTH_PREFIX && it.startsWith(text.lowercase()) }
            .takeIf { it >= 0 }?.plus(1)

    private const val DATE_PARTS = 3
    private const val FULL_YEAR_DIGITS = 4
    private const val CENTURY = 2000
    private const val MONTH_PREFIX = 3
    private val SEPARATORS = Regex("[-/. ,]+")
    private val TIME_SUFFIX = Regex("""[ T]+\d{1,2}:\d{2}(:\d{2})?(\s*[AaPp][Mm])?$""")
    private val MONTHS = listOf(
        "january", "february", "march", "april", "may", "june",
        "july", "august", "september", "october", "november", "december",
    )
}

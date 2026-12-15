package com.manikant.valo.domain.ingest.text

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** One date printed in a message. */
data class DateSpan(val printed: String, val date: LocalDate, val range: IntRange)

/**
 * Reads the dates Indian bank, card and UPI messages print: `05-02-26`, `07/04/2026`, `14Sep26`,
 * `21-Mar-26`, `26-OCT-26`, `12/DEC/2026`, `02 Jan 2026`, `17 Jan`, `Mar 05, 2026` and `2026-02-04`. Day comes
 * before month in numeric dates, as in India. A two-digit year is 20yy. A date without a year
 * takes the year of the day the message arrived, or the year before when that would put it more
 * than a day after the message.
 */
object DateText {

    private const val MONTHS = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|" +
        "sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"

    private val ISO = Regex("""(?<!\d)(\d{4})-(\d{2})-(\d{2})(?!\d)""")
    private val DAY_MONTH_YEAR = Regex("""(?<![\d/.-])(\d{1,2})([-/.])(\d{1,2})\2(\d{4}|\d{2})(?![\d/.-]\d|\d)""")
    private val DAY_NAME_YEAR = Regex(
        """(?<![\d])(\d{1,2})(?:[ -]?|/)($MONTHS)(?![a-z])(?:(?:[ ,-]{0,2}|/)(\d{4}|\d{2})(?![\d:]))?""",
        RegexOption.IGNORE_CASE,
    )
    private val NAME_DAY_YEAR = Regex(
        """(?<![a-z])($MONTHS)(?![a-z]) (\d{1,2})(?:,? (\d{4}))?(?!\d)""",
        RegexOption.IGNORE_CASE,
    )

    /** Tried in this order; a later pattern never overlaps a span an earlier one took. */
    private val READERS: List<Pair<Regex, (MatchResult, LocalDate) -> LocalDate?>> = listOf(
        ISO to { m, _ -> date(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) },
        DAY_MONTH_YEAR to { m, _ ->
            date(year(m.groupValues[4]), m.groupValues[3].toInt(), m.groupValues[1].toInt())
        },
        DAY_NAME_YEAR to { m, received ->
            dated(m.groupValues[3], month(m.groupValues[2]), m.groupValues[1].toInt(), received)
        },
        NAME_DAY_YEAR to { m, received ->
            dated(m.groupValues[3], month(m.groupValues[1]), m.groupValues[2].toInt(), received)
        },
    )

    /** Every date in [text], in order. [receivedOn] supplies a missing year. */
    fun spans(text: String, receivedOn: LocalDate): List<DateSpan> {
        val found = mutableListOf<DateSpan>()
        for ((regex, read) in READERS) {
            regex.findAll(text).forEach { match ->
                val printed = match.value.trimEnd(' ', ',', '-')
                val range = match.range.first until match.range.first + printed.length
                val free = found.none { it.range.first <= range.last && range.first <= it.range.last }
                val date = if (free) read(match, receivedOn) else null
                if (date != null) found += DateSpan(printed, date, range)
            }
        }
        return found.sortedBy { it.range.first }
    }

    /** The date [printed] is, when it is exactly one date and nothing else; `null` otherwise. */
    fun parse(printed: String, receivedOn: LocalDate): LocalDate? {
        val trimmed = printed.trim()
        return spans(trimmed, receivedOn).singleOrNull()?.takeIf { it.printed == trimmed }?.date
    }

    /** Whether [date] is printed somewhere in [text]. */
    fun contains(text: String, date: LocalDate, receivedOn: LocalDate): Boolean =
        spans(text, receivedOn).any { it.date == date }

    private fun year(printed: String): Int = printed.toInt().let { if (printed.length == 2) CENTURY + it else it }

    private fun dated(printedYear: String, month: Int, day: Int, received: LocalDate): LocalDate? {
        if (printedYear.isNotEmpty()) return date(year(printedYear), month, day)
        val sameYear = date(received.year, month, day)
        val latest = received.plus(1, DateTimeUnit.DAY)
        return if (sameYear != null && sameYear > latest) date(received.year - 1, month, day) else sameYear
    }

    private fun month(name: String): Int = MONTH_PREFIXES.indexOf(name.take(MONTH_PREFIX).lowercase()) + 1

    private fun date(year: Int, month: Int, day: Int): LocalDate? =
        if (month in 1..MONTHS_IN_YEAR && day in 1..MAX_DAY) {
            runCatching { LocalDate(year, month, day) }.getOrNull()
        } else {
            null
        }

    private val MONTH_PREFIXES =
        listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private const val MONTH_PREFIX = 3
    private const val MONTHS_IN_YEAR = 12
    private const val MAX_DAY = 31
    private const val CENTURY = 2000
}

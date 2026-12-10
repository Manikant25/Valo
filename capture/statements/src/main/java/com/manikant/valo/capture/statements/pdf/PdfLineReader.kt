package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.csv.StatementDates
import com.manikant.valo.capture.statements.table.BalanceLabels
import com.manikant.valo.capture.statements.table.MarkedAmount
import com.manikant.valo.core.common.money.Currency
import kotlinx.datetime.LocalDate

/**
 * A line that starts with a date and ends with amounts: a transaction or a dated balance row.
 * [amounts] are in printed order; `null` stands for a `-` in an empty column.
 */
internal class RowText(val date: LocalDate, val middle: String, val amounts: List<MarkedAmount?>)

/** The amounts a line ends with (`null` for a `-` in an empty column), and the text [before] them. */
internal class AmountTail(val before: String, val amounts: List<MarkedAmount?>)

/** A balance printed on its own line, such as `Opening Balance: 64,300.00` or `Balance C/F 1,200.00 Cr`. */
internal class LabelledBalance(val kind: BalanceLabels.Kind, val label: String, val amount: MarkedAmount)

/**
 * Reads single lines of extracted statement text. Amounts must have two decimals (`1,200.00`), as
 * every statement prints them, so references and narration numbers are never taken for amounts.
 */
internal class PdfLineReader(private val currency: Currency) {

    /** The line as a row, or `null` when it doesn't start with a date and end with an amount. */
    fun row(text: String, maxAmounts: Int): RowText? = leadingDate(text)?.let { (date, afterDate) ->
        tail(afterDate, maxAmounts)?.let { RowText(date, it.before, it.amounts) }
    }

    /**
     * A line that starts with a date and has no amount: the start of a row whose other cells
     * follow on later lines. PDF renderers that keep the file's drawing order put a wrapped
     * narration's lines between the date and the amounts.
     */
    fun rowStart(text: String): Pair<LocalDate, String>? = leadingDate(text)
        ?.takeUnless { AMOUNT_ANYWHERE.containsMatchIn(text) }
        ?.let { (date, rest) -> date to (leadingDate(rest)?.second ?: rest) }

    /** The end of a line: up to [maxAmounts] amounts, and the text before them. `null` without an amount. */
    fun tail(text: String, maxAmounts: Int): AmountTail? {
        // A second date right after the first is the value date.
        var rest = leadingDate(text)?.second ?: text
        val amounts = ArrayDeque<MarkedAmount?>()
        var next = lastAmount(rest)
        while (next != null && amounts.size < maxAmounts) {
            amounts.addFirst(next.second)
            rest = rest.substring(0, next.first).trim()
            next = lastAmount(rest)
        }
        return AmountTail(rest, amounts.toList()).takeUnless { amounts.all { it == null } }
    }

    /** The last token if it is an amount or a dash (`null`), with where it starts. */
    private fun lastAmount(text: String): Pair<Int, MarkedAmount?>? = AMOUNT_AT_END.find(text)?.let { match ->
        val token = match.groupValues[1]
        if (token in DASHES) {
            match.range.first to null
        } else {
            MarkedAmount.parse(token, currency)?.let { match.range.first to it }
        }
    }

    /** Whether the line holds data: a row, or any amount. Such a line is never a header or a wrapped narration. */
    fun hasData(text: String): Boolean = AMOUNT_ANYWHERE.containsMatchIn(text) || leadingDate(text) != null

    /**
     * Every labelled balance on the line, left to right (a summary line can hold several). Where
     * labels overlap (`Balance B/F` also contains `B/F`) the longer one wins.
     */
    fun labelledBalances(text: String): List<LabelledBalance> {
        val matches = LABELLED.flatMap { pattern ->
            pattern.regex.findAll(text).mapNotNull { match ->
                MarkedAmount.parse(match.groupValues[1], currency)
                    ?.let { match.range to LabelledBalance(pattern.kind, pattern.label, it) }
            }
        }.sortedWith(compareBy({ it.first.first }, { -it.first.last }))
        var end = -1
        return matches.filter { (range, _) -> (range.first > end).also { if (it) end = range.last } }.map { it.second }
    }

    /** The statement period, from a line like `Statement period: 01/01/2026 to 31/01/2026`. */
    fun period(text: String): Pair<LocalDate, LocalDate>? = PERIOD.find(text)?.let { match ->
        val start = StatementDates.parse(match.groupValues[1])
        val end = StatementDates.parse(match.groupValues[2])
        if (start != null && end != null && start <= end) start to end else null
    }

    private fun leadingDate(text: String): Pair<LocalDate, String>? = DATE_AT_START.find(text)?.let { match ->
        StatementDates.parse(match.value)?.let { date -> date to text.substring(match.range.last + 1).trim() }
    }

    private companion object {
        /** `2026-01-05`, `05/01/26`, `05.01.2026`, `05-Jan-26`, `05 Jan 2026`, `5 January 2026`. */
        const val DATE = """(?:\d{4}-\d{1,2}-\d{1,2}|\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4}|""" +
            """\d{1,2}[- ]?[A-Za-z]{3,9}[-, ]{1,2}\d{2,4})"""

        /** A sign must touch the number (or its currency): `- 1,200.00` is an empty column, then an amount. */
        const val AMOUNT = """[-+]?\(?(?:(?:₹|Rs\.?|INR)\s?)?[-+]?\d[\d,]*\.\d{2}\)?(?:\s?\(?(?:dr|cr)\.?\)?)?"""
        val DATE_AT_START = Regex("""^$DATE(?=\s|$)""")
        val AMOUNT_AT_END = Regex("""(?:^|\s)([-–—]|$AMOUNT)$""", RegexOption.IGNORE_CASE)
        val AMOUNT_ANYWHERE = Regex("""\d\.\d{2}(?!\d)""")
        val PERIOD = Regex(
            """\b(?:period|from)\b\D{0,12}?($DATE)\s*(?:to|-|–|till|until)\s*($DATE)""",
            RegexOption.IGNORE_CASE,
        )
        val DASHES = setOf("-", "–", "—")

        val LABELLED: List<LabelPattern> =
            BalanceLabels.OPENING.map { LabelPattern(BalanceLabels.Kind.OPENING, it) } +
                BalanceLabels.CLOSING.map { LabelPattern(BalanceLabels.Kind.CLOSING, it) }
    }

    /** A label such as `balance b f`, then an optional `(₹)` and `:`, then the amount. */
    private class LabelPattern(val kind: BalanceLabels.Kind, val label: String) {
        val regex = Regex(
            "(?<![A-Za-z0-9])" + label.split(" ").joinToString("[^A-Za-z0-9]{1,3}") + "(?![A-Za-z0-9])" +
                """\s*(?:\((?:₹|Rs\.?|INR)\))?\s*[:=]?\s*($AMOUNT)(?![\d,])""",
            RegexOption.IGNORE_CASE,
        )
    }
}

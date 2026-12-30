package com.manikant.valo.capture.quickadd

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.CurrencyMarkers
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.common.money.PrintedCurrency
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month

/**
 * What a receipt says, as far as the rules could tell: the shop, the total paid, its currency
 * and the date. Any of them may be missing; the user checks and edits every field before saving.
 */
data class ReceiptReading(
    val merchant: String?,
    val total: Money?,
    val date: LocalDate?,
    /** The total came from a "total" row; false when it is only the largest amount on the receipt. */
    val totalLabelled: Boolean,
    /**
     * Whether the text reads like a receipt or bill at all: at least one amount with decimals, and
     * one more sign of a receipt (a total row, a printed currency, a date, or a second amount). A
     * photo of a sign or a page of text isn't, and the scan says so instead of making a draft.
     */
    val looksLikeReceipt: Boolean = true,
)

/**
 * Reads a receipt's rows (OCR text, top to bottom) into a [ReceiptReading] (#304, phase 2). Plain
 * rules, so it works without the model:
 *
 * - **Total**: the amount on the strongest "total" row ("Grand total" beats "Amount due" beats
 *   "Total"), never a subtotal, tax, item count or saving. The amount may sit on the next row. With
 *   no such row, the largest amount is a guess ([ReceiptReading.totalLabelled] false).
 * - **Currency**: the marker printed by the total ("₹", "$", "EUR"…), else any marker on the
 *   receipt, else the home currency. Markers several currencies share follow [prefer].
 * - **Date**: the first date that is a real date, not after [today] and not more than a year
 *   before it. A day-first reading wins unless only month-first is a real date, or the currency
 *   is the US dollar.
 * - **Merchant**: the first of the top rows that reads like a name, not an address, phone,
 *   tax number, date or "receipt" heading.
 */
class ReceiptParser(private val home: Currency, private val prefer: List<Currency> = listOf(home)) {

    fun parse(rows: List<String>, today: LocalDate): ReceiptReading {
        val lines = rows.map { it.trim() }.filter { it.isNotEmpty() }
        val printed = printedCurrency(lines)
        val currency = printed ?: home
        val labelled = labelledTotal(lines, currency)
        val total = labelled ?: largestAmount(lines, currency)
        val date = ReceiptDates.first(lines, today, monthFirst = total?.currency?.code == "USD")
        val amountCount = lines.sumOf { amounts(it, currency).size }
        return ReceiptReading(
            merchant = merchant(lines),
            total = total,
            date = date,
            totalLabelled = labelled != null,
            looksLikeReceipt = amountCount > 0 &&
                (labelled != null || amountCount > 1 || printed != null || date != null),
        )
    }

    private fun labelledTotal(lines: List<String>, fallback: Currency): Money? = lines.withIndex()
        .mapNotNull { (index, line) -> totalRank(line)?.let { rank -> Triple(rank, index, line) } }
        .sortedWith(compareBy<Triple<Int, Int, String>> { it.first }.thenByDescending { it.second })
        .firstNotNullOfOrNull { (_, index, line) ->
            amounts(line, fallback).lastOrNull()
                ?: lines.getOrNull(index + 1)?.let { amounts(it, fallback).lastOrNull() }
        }

    /** 0 is the strongest "total" label; null when the row isn't a total. */
    private fun totalRank(line: String): Int? {
        val words = line.lowercase()
        return when {
            NOT_TOTAL.containsMatchIn(words) -> null
            GRAND_TOTAL.containsMatchIn(words) -> 0
            AMOUNT_DUE.containsMatchIn(words) -> 1
            TOTAL.containsMatchIn(words) -> 2
            else -> null
        }
    }

    private fun largestAmount(lines: List<String>, fallback: Currency): Money? =
        lines.filterNot { NOT_TOTAL.containsMatchIn(it.lowercase()) || PHONE.containsMatchIn(it) }
            .flatMap { amounts(it, fallback) }
            .maxByOrNull { it.minor }

    /** Amounts printed with decimals on [line], in their printed currency or [fallback]. */
    internal fun amounts(line: String, fallback: Currency): List<Money> = AMOUNT.findAll(line).mapNotNull { match ->
        val currency = when (val printed = CurrencyMarkers.read(line, match.range, prefer)) {
            is PrintedCurrency.Known -> printed.currency
            else -> fallback
        }
        MoneyParser.parse(decimalPoint(match.value), currency)?.takeIf { it.minor > 0 }
    }.toList()

    /** The currency printed by the receipt's first marked amount, or null when none is marked. */
    private fun printedCurrency(lines: List<String>): Currency? = lines.firstNotNullOfOrNull { line ->
        AMOUNT.findAll(line).firstNotNullOfOrNull { match ->
            (CurrencyMarkers.read(line, match.range, prefer) as? PrintedCurrency.Known)?.currency
        }
    }

    private fun merchant(lines: List<String>): String? = lines.take(MERCHANT_ROWS).firstOrNull { line ->
        val letters = line.count(Char::isLetter)
        letters >= MIN_NAME_LETTERS &&
            line.count(Char::isDigit) < letters &&
            !NOT_A_NAME.containsMatchIn(line.lowercase()) &&
            !PHONE.containsMatchIn(line) &&
            !ReceiptDates.looksLikeDate(line)
    }?.let(::tidyName)

    private fun tidyName(line: String): String = line.replace(SPACES, " ").trim(' ', '*', '-', '=', '.', ',')

    private companion object {
        const val MERCHANT_ROWS = 5
        const val MIN_NAME_LETTERS = 3

        /**
         * A printed amount with two decimals: "1,250.00", "₹ 450.50", "12,50" (decimal comma). A
         * space never groups thousands, so "Qty 1 450.00" isn't read as 1,450.
         */
        val AMOUNT = Regex("""(?<![\d.,])-?\d{1,3}(?:[,.]\d{3})*[.,]\d{2}(?!\d)|(?<![\d.,])-?\d+[.,]\d{2}(?!\d)""")

        val GRAND_TOTAL = Regex("""grand\s*total|total\s*(amount|payable|paid|due)|net\s*(total|amount|payable)""")
        val AMOUNT_DUE = Regex("""amount\s*(due|payable|paid)|balance\s*due|to\s*pay|bill\s*amount""")
        val TOTAL = Regex("""\btotal\b|\btotal:""")
        val NOT_TOTAL = Regex(
            """sub\s*-?\s*total|total\s*(tax|gst|vat|items?|qty|quantity|savings?|discount)|""" +
                """\b(savings?|you\s*saved|discount|change|tendered|cash\s*paid|round\s*off)\b""",
        )
        val NOT_A_NAME = Regex(
            """\b(tax\s*invoice|invoice|receipt|bill\s*(no|number)|gstin|gst|vat|tin|phone|tel|mob|""" +
                """www\.|http|email|@|road|rd\.|street|st\.|floor|near|cashier|table|order|welcome|thank|visit)\b""",
        )
        val PHONE = Regex("""\+?\d[\d -]{8,}\d""")
        val SPACES = Regex("""\s+""")

        /** "12,50" with a decimal comma becomes "12.50"; "1,250.00" and "1.250,00" read as thousands. */
        fun decimalPoint(amount: String): String {
            val digits = amount.replace(" ", "")
            val last = digits.lastIndexOfAny(charArrayOf('.', ','))
            if (last < 0) return digits
            val whole = digits.substring(0, last).replace(",", "").replace(".", "")
            return "$whole.${digits.substring(last + 1)}"
        }
    }
}

/** Dates printed on receipts, in the shapes shops print them. */
internal object ReceiptDates {

    /**
     * The first real date on the receipt, not after [today] and not more than a year before it.
     * Day first unless only month first is a real date, or [monthFirst] (a dollar receipt).
     */
    fun first(lines: List<String>, today: LocalDate, monthFirst: Boolean): LocalDate? {
        val earliest = LocalDate(today.year - 1, today.month, minOf(today.day, LAST_DAY_IN_EVERY_MONTH))
        return lines.asSequence()
            .flatMap { line -> dates(line, monthFirst) }
            .firstOrNull { it in earliest..today }
    }

    private fun dates(line: String, monthFirst: Boolean): Sequence<LocalDate> = sequence {
        ISO_DATE.findAll(line).forEach { m ->
            val (y, mo, d) = m.destructured
            date(y.toInt(), mo.toInt(), d.toInt())?.let { yield(it) }
        }
        NUMERIC_DATE.findAll(line).forEach { m ->
            val (a, b, y) = m.destructured
            val year = fullYear(y.toInt())
            val dayFirst = date(year, b.toInt(), a.toInt())
            val monthFirstDate = date(year, a.toInt(), b.toInt())
            val pick = if (monthFirst) monthFirstDate ?: dayFirst else dayFirst ?: monthFirstDate
            pick?.let { yield(it) }
        }
        NAMED_DAY_FIRST.findAll(line).forEach { m ->
            val (d, name, y) = m.destructured
            month(name)?.let { mo -> date(fullYear(y.toInt()), mo, d.toInt())?.let { yield(it) } }
        }
        NAMED_MONTH_FIRST.findAll(line).forEach { m ->
            val (name, d, y) = m.destructured
            month(name)?.let { mo -> date(fullYear(y.toInt()), mo, d.toInt())?.let { yield(it) } }
        }
    }

    private fun date(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate(year, month, day) }.getOrNull()

    private fun fullYear(year: Int): Int = if (year < CENTURY) TWO_THOUSAND + year else year

    private fun month(name: String): Int? =
        Month.entries.firstOrNull { it.name.startsWith(name.take(MONTH_PREFIX).uppercase()) }?.ordinal?.plus(1)

    fun looksLikeDate(line: String): Boolean = DATE_PATTERNS.any { it.containsMatchIn(line) }

    private const val CENTURY = 100
    private const val TWO_THOUSAND = 2000
    private const val LAST_DAY_IN_EVERY_MONTH = 28
    private const val MONTH_PREFIX = 3

    private val ISO_DATE = Regex("""\b(20\d{2}) ?[-/.] ?(\d{1,2}) ?[-/.] ?(\d{1,2})\b""")
    private val NUMERIC_DATE = Regex("""\b(\d{1,2}) ?[-/.] ?(\d{1,2}) ?[-/.] ?(\d{2}|\d{4})\b""")
    private val NAMED_DAY_FIRST = Regex("""\b(\d{1,2})[ -]([A-Za-z]{3,9})[ ,-]+(\d{2}|\d{4})\b""")
    private val NAMED_MONTH_FIRST = Regex("""\b([A-Za-z]{3,9})[ .-](\d{1,2}),?[ -](\d{4})\b""")
    private val DATE_PATTERNS = listOf(ISO_DATE, NUMERIC_DATE, NAMED_DAY_FIRST, NAMED_MONTH_FIRST)
}

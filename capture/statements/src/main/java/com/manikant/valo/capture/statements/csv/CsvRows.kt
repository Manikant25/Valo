package com.manikant.valo.capture.statements.csv

import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Direction
import kotlinx.datetime.LocalDate

/** Ends parsing with a problem; [CsvStatementParser.parse] turns it into a rejection. */
internal class StatementRejection(val problem: StatementProblem) : Exception()

internal fun reject(problem: StatementProblem): Nothing = throw StatementRejection(problem)

/** One transaction row, read but not yet checked against its neighbours. */
internal class CsvRow(
    /** CSV record number, from 1. */
    val number: Int,
    val date: LocalDate,
    val description: String,
    /** Never negative; [direction] carries the sign. */
    val amount: Money,
    val direction: Direction,
    val refNo: String?,
    val balance: Money?,
) {
    /** Credits positive, debits negative. */
    val signed: Money get() = if (direction == Direction.DEBIT) -amount else amount
}

/** Reads the cells of one record into a [CsvRow], given the header's column positions. */
internal class CsvRowReader(
    private val format: CsvStatementFormat,
    private val columns: Map<String, Int>,
    private val currency: Currency,
) {
    fun read(record: List<String>, number: Int, date: LocalDate): CsvRow {
        val (amount, direction) = when (val amounts = format.amounts) {
            is AmountColumns.DebitCredit -> debitOrCredit(record, number, amounts)
            is AmountColumns.Signed -> signed(record, number, amounts)
            is AmountColumns.WithIndicator -> withIndicator(record, number, amounts)
        }
        return CsvRow(
            number = number,
            date = date,
            description = cell(record, format.description).trim(),
            amount = amount,
            direction = direction,
            refNo = format.reference?.let { cell(record, it).trim() }?.takeUnless { it.isBlankCell() },
            balance = format.balance?.let { column -> balance(record, number, column) },
        )
    }

    fun cell(record: List<String>, column: String): String =
        columns[normalizeColumn(column)]?.let { record.getOrNull(it) }.orEmpty()

    private fun debitOrCredit(
        record: List<String>,
        number: Int,
        amounts: AmountColumns.DebitCredit,
    ): Pair<Money, Direction> {
        val debit = unsigned(record, number, amounts.debit)
        val credit = unsigned(record, number, amounts.credit)
        return when {
            debit != null && (credit == null || (credit.isZero && !debit.isZero)) -> debit to Direction.DEBIT
            credit != null && (debit == null || debit.isZero) -> credit to Direction.CREDIT
            else -> reject(StatementProblem.AmbiguousAmount(number))
        }
    }

    private fun signed(record: List<String>, number: Int, amounts: AmountColumns.Signed): Pair<Money, Direction> {
        val text = cell(record, amounts.amount)
        val (amount, marker) = marked(text) ?: badAmount(number, amounts.amount, text)
        val bySign = if (amount.isNegative) amounts.negativeMeans else amounts.negativeMeans.opposite()
        return magnitude(amount) to (marker ?: bySign)
    }

    private fun withIndicator(
        record: List<String>,
        number: Int,
        amounts: AmountColumns.WithIndicator,
    ): Pair<Money, Direction> {
        val amount = unsigned(record, number, amounts.amount) ?: badAmount(number, amounts.amount, "")
        val indicatorText = cell(record, amounts.indicator)
        val direction = indicator(indicatorText) ?: reject(StatementProblem.BadIndicator(number, indicatorText.trim()))
        return amount to direction
    }

    /** A balance; `Dr` marks an overdrawn (negative) one. `null` when the cell is empty. */
    private fun balance(record: List<String>, number: Int, column: String): Money? {
        val text = cell(record, column).takeUnless { it.isBlankCell() } ?: return null
        val (amount, marker) = marked(text) ?: badAmount(number, column, text)
        return if (marker == Direction.DEBIT) -magnitude(amount) else amount
    }

    /** A non-negative amount, or `null` when the cell is empty. */
    private fun unsigned(record: List<String>, number: Int, column: String): Money? {
        val text = cell(record, column).takeUnless { it.isBlankCell() } ?: return null
        return MoneyParser.parse(text, currency)?.takeUnless { it.isNegative } ?: badAmount(number, column, text)
    }

    /** An amount with an optional trailing `Dr`/`Cr` marker: `1,200.00 Dr`, `1200.00Cr`, `450 (Cr)`. */
    private fun marked(text: String): Pair<Money, Direction?>? {
        val match = DIRECTION_MARKER.matchEntire(text.trim())
        val amountText = match?.groupValues?.get(1) ?: text
        val marker = match?.groupValues?.get(2)?.let(::indicator)
        return MoneyParser.parse(amountText, currency)?.let { it to marker }
    }

    private fun badAmount(row: Int, column: String, text: String): Nothing =
        reject(StatementProblem.BadAmount(row, column, text.trim()))

    private companion object {
        val DIRECTION_MARKER = Regex("""^(.*?)[\s.]*\(?(dr|cr)\.?\)?$""", RegexOption.IGNORE_CASE)
    }
}

/**
 * Puts rows oldest first. The running balance must follow from the amounts in one of the two
 * orders; without balances, the first and last dates decide.
 */
internal fun inDateOrder(rows: List<CsvRow>): List<CsvRow> {
    val reversed = rows.reversed()
    val forwardBreak = firstBalanceBreak(rows)
    return when {
        rows.none { it.balance != null } -> if (rows.first().date > rows.last().date) reversed else rows
        forwardBreak == null -> rows
        firstBalanceBreak(reversed) == null -> reversed
        else -> reject(StatementProblem.RunningBalanceBroken(forwardBreak))
    }
}

/** The row number where the running balance first stops adding up, or `null` if it never does. */
private fun firstBalanceBreak(rows: List<CsvRow>): Int? {
    var running: Money? = null
    for (row in rows) {
        val expected = running?.plus(row.signed)
        if (row.balance != null && expected != null && row.balance != expected) return row.number
        running = row.balance ?: expected
    }
    return null
}

/** Opening balance implied by the first running balance, for rows in date order. */
internal fun derivedOpening(rows: List<CsvRow>, currency: Currency): Money? {
    val first = rows.indexOfFirst { it.balance != null }
    val balance = rows.getOrNull(first)?.balance ?: return null
    return balance - rows.take(first + 1).map { it.signed }.sum(currency)
}

/** Closing balance implied by the last running balance, for rows in date order. */
internal fun derivedClosing(rows: List<CsvRow>, currency: Currency): Money? {
    val last = rows.indexOfLast { it.balance != null }
    val balance = rows.getOrNull(last)?.balance ?: return null
    return balance + rows.drop(last + 1).map { it.signed }.sum(currency)
}

internal fun String.isBlankCell(): Boolean = trim().let { it.isEmpty() || it in DASHES }

private fun Direction.opposite(): Direction = if (this == Direction.DEBIT) Direction.CREDIT else Direction.DEBIT

private fun magnitude(amount: Money): Money = if (amount.isNegative) -amount else amount

private fun indicator(text: String): Direction? = when (normalizeColumn(text)) {
    in DEBIT_INDICATORS -> Direction.DEBIT
    in CREDIT_INDICATORS -> Direction.CREDIT
    else -> null
}

private val DEBIT_INDICATORS = setOf("dr", "d", "debit", "withdrawal", "w", "db")
private val CREDIT_INDICATORS = setOf("cr", "c", "credit", "deposit")
private val DASHES = setOf("-", "–", "—")

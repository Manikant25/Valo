package com.manikant.valo.capture.statements.csv

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.capture.statements.table.BalanceLabels
import com.manikant.valo.capture.statements.table.MarkedAmount
import com.manikant.valo.capture.statements.table.StatementRow
import com.manikant.valo.capture.statements.table.indicator
import com.manikant.valo.capture.statements.table.magnitude
import com.manikant.valo.capture.statements.table.opposite
import com.manikant.valo.capture.statements.table.reject
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.model.Direction
import kotlinx.datetime.LocalDate

/** Reads the cells of one record into a [StatementRow], given the header's column positions. */
internal class CsvRowReader(
    private val format: CsvStatementFormat,
    private val columns: Map<String, Int>,
    private val currency: Currency,
    private val semantics: BalanceSemantics,
) {
    /**
     * A balance row (`OPENING BALANCE`, `Balance C/F`, `Total Amount Due`): a label as description.
     * Its balance is the balance column's, else the amount printed in an amount column.
     */
    class BalanceRow(val kind: BalanceLabels.Kind, val balance: Money?)

    fun read(record: List<String>, number: Int, date: LocalDate): StatementRow {
        val (amount, direction) = when (val amounts = format.amounts) {
            is AmountColumns.DebitCredit -> debitOrCredit(record, number, amounts)
            is AmountColumns.Signed -> signed(record, number, amounts)
            is AmountColumns.WithIndicator -> withIndicator(record, number, amounts)
        }
        return StatementRow(
            number = number,
            date = date,
            description = cell(record, format.description).trim(),
            amount = amount,
            direction = direction,
            refNo = format.reference?.let { cell(record, it).trim() }?.takeUnless { it.isBlankCell() },
            balance = format.balance?.let { column -> balance(record, number, column) },
        )
    }

    /**
     * The record as a [BalanceRow], or `null` when it is a transaction row. A balance label is
     * never a transaction, even with an amount: some files print the opening balance in the
     * Credit column, or a card's total amount due in the Debit column (QA-12).
     */
    fun balanceRow(record: List<String>, number: Int): BalanceRow? {
        val kind = BalanceLabels.kind(cell(record, format.description)) ?: return null
        val balance = format.balance?.let { column -> balance(record, number, column) }
        return BalanceRow(kind, balance ?: printedAmount(record, number))
    }

    /**
     * The amount a balance row prints in its amount columns, as money held: in the Debit column it
     * is money owed (a card's amount due, an overdraft), in the Credit column money the user has;
     * a signed amount is read like a balance, with the [semantics]. `null` when the row prints none.
     */
    private fun printedAmount(record: List<String>, number: Int): Money? {
        val (column, side) = when (val amounts = format.amounts) {
            is AmountColumns.DebitCredit -> if (cell(record, amounts.debit).isBlankCell()) {
                amounts.credit to Direction.CREDIT
            } else {
                amounts.debit to Direction.DEBIT
            }

            is AmountColumns.Signed -> amounts.amount to null

            is AmountColumns.WithIndicator -> amounts.amount to indicator(cell(record, amounts.indicator))
        }
        return cell(record, column).takeUnless { it.isBlankCell() }?.let { text ->
            val printed = MarkedAmount.parse(text, currency) ?: badAmount(number, column, text)
            printed.copy(marker = printed.marker ?: side).heldBalance(semantics)
        }
    }

    /**
     * The file's last record ends before a cell the format maps (its amounts or balance), though
     * it has a date: the file was cut short in that row.
     */
    fun cutShort(record: List<String>): Boolean {
        val dated = StatementDates.parse(cell(record, format.date)) != null
        val mapped = (format.amounts.columns + listOfNotNull(format.balance)).mapNotNull {
            columns[normalizeColumn(it)]
        }
        return dated && mapped.any { it >= record.size }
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
        val (amount, marker) = MarkedAmount.parse(text, currency) ?: badAmount(number, amounts.amount, text)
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

    /** A balance as money held (see [BalanceSemantics]); `null` when the cell is empty. */
    private fun balance(record: List<String>, number: Int, column: String): Money? {
        val text = cell(record, column).takeUnless { it.isBlankCell() } ?: return null
        return (MarkedAmount.parse(text, currency) ?: badAmount(number, column, text)).heldBalance(semantics)
    }

    /** A non-negative amount, or `null` when the cell is empty. */
    private fun unsigned(record: List<String>, number: Int, column: String): Money? {
        val text = cell(record, column).takeUnless { it.isBlankCell() } ?: return null
        return MoneyParser.parse(text, currency)?.takeUnless { it.isNegative } ?: badAmount(number, column, text)
    }

    private fun badAmount(row: Int, column: String, text: String): Nothing =
        reject(StatementProblem.BadAmount(row, column, text.trim()))
}

internal fun String.isBlankCell(): Boolean = trim().let { it.isEmpty() || it in DASHES }

private val DASHES = setOf("-", "–", "—")

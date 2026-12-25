package com.manikant.valo.capture.statements.csv

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.capture.statements.table.BalanceLabels
import com.manikant.valo.capture.statements.table.PrintedBalances
import com.manikant.valo.capture.statements.table.StatementAssembler
import com.manikant.valo.capture.statements.table.StatementRejection
import com.manikant.valo.capture.statements.table.StatementRow
import com.manikant.valo.capture.statements.table.reject
import com.manikant.valo.core.common.digest.Sha256
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.model.Statement
import kotlinx.datetime.LocalDate

/**
 * Turns a bank or card statement exported as CSV into a [Statement], or says why it can't.
 *
 * - **Table:** the header is the first row containing every mapped column; anything above it
 *   (account details, address) is ignored. Rows without a date are skipped (blank lines, wrapped
 *   text); the table ends at the first row whose date cell isn't a date (totals, footers). A
 *   transaction-like row after that rejects the file instead of being dropped silently.
 * - **Balance rows:** a row whose description is a balance label (`OPENING BALANCE`,
 *   `Balance B/F`, `CLOSING BALANCE`, `Total Amount Due`…) gives the printed opening or closing
 *   balance, from its balance cell or else its amount, and its date starts or ends the period. It
 *   is never a line, even with an amount in the Debit or Credit column.
 * - **Amounts:** integer arithmetic only, through [MoneyParser]: Indian or international grouping,
 *   `Dr`/`Cr` markers, signs or accounting parentheses. Card and BNPL balances are read as owed
 *   ([BalanceSemantics.OWED]).
 * - **Checks:** see [StatementAssembler]: running balance, printed balances, and opening + credits −
 *   debits = closing. A file cut short (its last row missing the cells it maps, or a quote never
 *   closed) is rejected: the cut may have shortened an amount.
 *
 * Ids are content hashes: the statement's from the file text, each line's from its fields.
 */
object CsvStatementParser {

    /** Parses with [format], or with [CsvStatementFormat.detect] on the first plausible header row when `null`. */
    fun parse(
        csv: String,
        format: CsvStatementFormat? = null,
        options: StatementImportOptions = StatementImportOptions(),
    ): StatementImportResult = try {
        val file = CsvReader.readChecked(csv, format?.delimiter ?: ',')
        val records = file.records
        val resolved = format ?: detect(records) ?: reject(StatementProblem.HeaderNotFound(emptyList()))
        if (file.endsInsideQuotes) reject(StatementProblem.CutShort(records.size))
        StatementImportResult.Imported(read(records, resolved, options, statementId = Sha256.hex(csv)))
    } catch (rejection: StatementRejection) {
        StatementImportResult.Rejected(rejection.problem)
    }

    /** The format of the first of the leading rows that looks like a statement header. */
    fun detect(csv: String, delimiter: Char = ','): CsvStatementFormat? =
        detect(CsvReader.read(csv, delimiter), delimiter)

    private fun detect(records: List<List<String>>, delimiter: Char = ','): CsvStatementFormat? =
        records.take(HEADER_SEARCH_ROWS).firstNotNullOfOrNull { CsvStatementFormat.detect(it, delimiter) }

    private fun read(
        records: List<List<String>>,
        format: CsvStatementFormat,
        options: StatementImportOptions,
        statementId: String,
    ): Statement {
        val headerIndex = findHeader(records, format)
        val columns = records[headerIndex].withIndex().associate { (i, name) -> normalizeColumn(name) to i }
        val rowReader = CsvRowReader(format, columns, options.currency, options.balanceSemantics)
        val table = readRows(records, headerIndex, format, rowReader)
        val last = records.lastIndex
        if (last > headerIndex && rowReader.cutShort(records[last])) reject(StatementProblem.CutShort(last + 1))
        return StatementAssembler.assemble(table.rows, table.printed, options, statementId)
    }

    private fun findHeader(records: List<List<String>>, format: CsvStatementFormat): Int {
        val required = format.requiredColumns.map(::normalizeColumn)
        val index = records.indexOfFirst { record -> record.map(::normalizeColumn).containsAll(required) }
        if (index < 0) {
            val best = records.maxByOrNull { record -> required.count { it in record.map(::normalizeColumn) } }
            val present = best.orEmpty().map(::normalizeColumn)
            reject(StatementProblem.HeaderNotFound(format.requiredColumns.filter { normalizeColumn(it) !in present }))
        }
        return index
    }

    private class Table(val rows: List<StatementRow>, val printed: PrintedBalances)

    private fun readRows(
        records: List<List<String>>,
        headerIndex: Int,
        format: CsvStatementFormat,
        rowReader: CsvRowReader,
    ): Table {
        val rows = mutableListOf<StatementRow>()
        var printed = PrintedBalances()
        var tableEnded = false
        for (index in headerIndex + 1 until records.size) {
            val record = records[index]
            val number = index + 1
            val dateText = rowReader.cell(record, format.date)
            val date = StatementDates.parse(dateText)
            val balanceRow = rowReader.balanceRow(record, number)
            when {
                // Anywhere, dated or not: some files print the closing balance below the totals.
                balanceRow != null -> printed = printed.with(balanceRow, date)

                dateText.isBlankCell() -> continue

                date == null && rows.isEmpty() -> reject(StatementProblem.BadDate(number, dateText.trim()))

                date == null -> tableEnded = true

                tableEnded -> reject(StatementProblem.RowAfterTable(number))

                else -> rows += rowReader.read(record, number, date)
            }
        }
        return Table(rows, printed)
    }

    /** The first opening and the last closing balance row count (page-wise carry-forwards repeat them). */
    private fun PrintedBalances.with(row: CsvRowReader.BalanceRow, date: LocalDate?): PrintedBalances = when {
        row.balance == null -> this
        row.kind == BalanceLabels.Kind.CLOSING -> copy(closing = row.balance, closingDate = date)
        opening != null -> this
        else -> copy(opening = row.balance, openingDate = date)
    }

    private const val HEADER_SEARCH_ROWS = 40
}

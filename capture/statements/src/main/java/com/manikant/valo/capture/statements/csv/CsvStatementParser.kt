package com.manikant.valo.capture.statements.csv

import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.core.common.digest.Sha256
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine

/**
 * Turns a bank statement exported as CSV into a [Statement], or says why it can't.
 *
 * - **Table:** the header is the first row containing every mapped column; anything above it
 *   (account details, address) is ignored. Rows without a date are skipped (blank lines, wrapped
 *   text); the table ends at the first row whose date cell isn't a date (totals, footers). A
 *   transaction-like row after that rejects the file instead of being dropped silently.
 * - **Amounts:** integer arithmetic only, through [MoneyParser]: Indian or international grouping,
 *   `Dr`/`Cr` markers, signs or accounting parentheses.
 * - **Order:** the running balance decides whether the file is oldest or newest first; without a
 *   balance column the dates do. Lines in the result are always oldest first.
 * - **Checks:** each running balance must follow from the one before, and opening + credits −
 *   debits must equal closing ([Statement.balances]). Opening and closing come from the options,
 *   or else from the running balance.
 *
 * Ids are content hashes: the statement's from the file text, each line's from its fields, so the
 * same line in two overlapping statements gets the same id.
 */
object CsvStatementParser {

    /** Parses with [format], or with [CsvStatementFormat.detect] on the first plausible header row when `null`. */
    fun parse(
        csv: String,
        format: CsvStatementFormat? = null,
        options: StatementImportOptions = StatementImportOptions(),
    ): StatementImportResult = try {
        val records = CsvReader.read(csv, format?.delimiter ?: ',')
        val resolved = format ?: detect(records) ?: reject(StatementProblem.HeaderNotFound(emptyList()))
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
        val rowReader = CsvRowReader(format, columns, options.currency)
        val rows = inDateOrder(readRows(records, headerIndex, format, rowReader))
        val opening = options.openingBalance ?: derivedOpening(rows, options.currency)
        val closing = options.closingBalance ?: derivedClosing(rows, options.currency)
        if (opening == null || closing == null) reject(StatementProblem.BalancesUnknown)
        val statement = Statement(
            id = statementId,
            instrumentLast4 = options.instrumentLast4,
            periodStart = options.periodStart ?: rows.minOf { it.date },
            periodEnd = options.periodEnd ?: rows.maxOf { it.date },
            openingBalance = opening,
            closingBalance = closing,
            lines = toLines(rows, options.instrumentLast4),
        )
        if (!statement.balances) {
            val expected = opening + rows.map { it.signed }.sum(options.currency)
            reject(StatementProblem.DoesNotBalance(expectedClosing = expected, closing = closing))
        }
        return statement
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

    private fun readRows(
        records: List<List<String>>,
        headerIndex: Int,
        format: CsvStatementFormat,
        rowReader: CsvRowReader,
    ): List<CsvRow> {
        val rows = mutableListOf<CsvRow>()
        var tableEnded = false
        for (index in headerIndex + 1 until records.size) {
            val record = records[index]
            val number = index + 1
            val dateText = rowReader.cell(record, format.date)
            if (dateText.isBlankCell()) continue
            val date = StatementDates.parse(dateText)
            when {
                date == null && rows.isEmpty() -> reject(StatementProblem.BadDate(number, dateText.trim()))
                date == null -> tableEnded = true
                tableEnded -> reject(StatementProblem.RowAfterTable(number))
                else -> rows += rowReader.read(record, number, date)
            }
        }
        if (rows.isEmpty()) reject(StatementProblem.NoTransactions)
        return rows
    }

    private fun toLines(rows: List<CsvRow>, instrumentLast4: String?): List<StatementLine> {
        val seen = mutableMapOf<String, Int>()
        return rows.map { row ->
            val content = listOf(
                instrumentLast4.orEmpty(),
                row.date.toString(),
                row.description,
                row.direction.name,
                row.amount.minor.toString(),
                row.balance?.minor?.toString().orEmpty(),
                row.refNo.orEmpty(),
            ).joinToString(separator = "") { "${it.length}:$it" }
            // Two identical lines (same tea, same price, same day, no balance column) stay distinct.
            val occurrence = (seen[content] ?: 0) + 1
            seen[content] = occurrence
            StatementLine(
                id = Sha256.hex("$content#$occurrence"),
                date = row.date,
                description = row.description,
                amount = row.amount,
                direction = row.direction,
                refNo = row.refNo,
                balanceAfter = row.balance,
            )
        }
    }

    private const val HEADER_SEARCH_ROWS = 40
}

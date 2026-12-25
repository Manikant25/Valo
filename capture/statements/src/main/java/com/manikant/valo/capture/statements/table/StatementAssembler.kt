package com.manikant.valo.capture.statements.table

import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.core.common.digest.Sha256
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.StatementLine

/**
 * The checks every statement goes through, whatever file it came from (CSV or PDF):
 *
 * - **Order:** the running balance decides whether the rows are oldest or newest first; without a
 *   balance column the dates do. Lines in the result are always oldest first.
 * - **Running balance:** each balance must follow from the one before, and printed opening and
 *   closing balances must agree with the first and last running balance. Rows after the last
 *   running balance need a printed closing balance to check them.
 * - **Balance:** opening + credits − debits must equal closing ([Statement.balances]). Opening and
 *   closing come from the options, else from what the file prints, else from the running balance.
 *
 * Line ids are content hashes of the line's fields, so the same line in two overlapping
 * statements, or in the CSV and the PDF of the same month, gets the same id.
 */
internal object StatementAssembler {

    fun assemble(
        rows: List<StatementRow>,
        printed: PrintedBalances,
        options: StatementImportOptions,
        statementId: String,
    ): Statement {
        if (rows.isEmpty()) return quietPeriod(printed, options, statementId)
        val ordered = inDateOrder(rows)
        val derivedOpening = derivedOpening(ordered, options.currency)
        val derivedClosing = derivedClosing(ordered, options.currency)
        agree(printed.opening, derivedOpening, ordered.firstOrNull { it.balance != null })
        agree(printed.closing, derivedClosing, ordered.lastOrNull { it.balance != null })
        checkedToTheEnd(ordered, closingGiven = printed.closing != null || options.closingBalance != null)
        val semantics = options.balanceSemantics
        val opening = options.openingBalance?.let(semantics::held) ?: printed.opening ?: derivedOpening
        val closing = options.closingBalance?.let(semantics::held) ?: printed.closing ?: derivedClosing
        if (opening == null || closing == null) reject(StatementProblem.BalancesUnknown)
        val statement = Statement(
            id = statementId,
            instrumentLast4 = options.instrumentLast4,
            periodStart = options.periodStart ?: printed.openingDate ?: ordered.minOf { it.date },
            periodEnd = options.periodEnd ?: printed.closingDate ?: ordered.maxOf { it.date },
            openingBalance = opening,
            closingBalance = closing,
            lines = toLines(ordered, options.instrumentLast4),
        )
        if (!statement.balances) {
            val expected = opening + ordered.map { it.signed }.sum(options.currency)
            reject(StatementProblem.DoesNotBalance(expectedClosing = expected, closing = closing))
        }
        return statement
    }

    /**
     * A month without transactions is a statement too, when the file prints both balances and the
     * period; otherwise an empty table means nothing was read.
     */
    private fun quietPeriod(printed: PrintedBalances, options: StatementImportOptions, statementId: String): Statement {
        val semantics = options.balanceSemantics
        val opening = options.openingBalance?.let(semantics::held) ?: printed.opening
        val closing = options.closingBalance?.let(semantics::held) ?: printed.closing
        val start = options.periodStart ?: printed.openingDate ?: reject(StatementProblem.NoTransactions)
        val end = options.periodEnd ?: printed.closingDate ?: reject(StatementProblem.NoTransactions)
        if (opening == null || closing == null) reject(StatementProblem.NoTransactions)
        if (opening != closing) reject(StatementProblem.DoesNotBalance(expectedClosing = opening, closing = closing))
        return Statement(statementId, options.instrumentLast4, start, end, opening, closing, lines = emptyList())
    }

    /**
     * With a running balance and no printed closing balance, rows after the last balance (in date
     * order) are checked by nothing: their amounts would only set the closing balance. A file cut
     * short there, or a balance cell left empty, would import wrong amounts unnoticed.
     */
    private fun checkedToTheEnd(rows: List<StatementRow>, closingGiven: Boolean) {
        val last = rows.indexOfLast { it.balance != null }
        if (closingGiven || last < 0) return
        rows.getOrNull(last + 1)?.let { reject(StatementProblem.Unchecked(it.number)) }
    }

    /** A printed balance that contradicts the running balance means a row was misread or is missing. */
    private fun agree(printed: Money?, derived: Money?, row: StatementRow?) {
        if (row == null || printed == null || derived == null) return
        if (printed != derived) reject(StatementProblem.RunningBalanceBroken(row.number))
    }

    private fun toLines(rows: List<StatementRow>, instrumentLast4: String?): List<StatementLine> {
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
}

/**
 * Puts rows oldest first. The running balance must follow from the amounts in one of the two
 * orders; without balances, the first and last dates decide.
 */
internal fun inDateOrder(rows: List<StatementRow>): List<StatementRow> {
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
private fun firstBalanceBreak(rows: List<StatementRow>): Int? {
    var running: Money? = null
    for (row in rows) {
        val expected = running?.plus(row.signed)
        if (row.balance != null && expected != null && row.balance != expected) return row.number
        running = row.balance ?: expected
    }
    return null
}

/** Opening balance implied by the first running balance, for rows in date order. */
internal fun derivedOpening(rows: List<StatementRow>, currency: Currency): Money? {
    val first = rows.indexOfFirst { it.balance != null }
    val balance = rows.getOrNull(first)?.balance ?: return null
    return balance - rows.take(first + 1).map { it.signed }.sum(currency)
}

/** Closing balance implied by the last running balance, for rows in date order. */
internal fun derivedClosing(rows: List<StatementRow>, currency: Currency): Money? {
    val last = rows.indexOfLast { it.balance != null }
    val balance = rows.getOrNull(last)?.balance ?: return null
    return balance + rows.drop(last + 1).map { it.signed }.sum(currency)
}

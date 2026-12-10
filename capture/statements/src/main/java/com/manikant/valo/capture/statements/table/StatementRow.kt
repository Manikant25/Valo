package com.manikant.valo.capture.statements.table

import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import kotlinx.datetime.LocalDate

/** Ends parsing with a problem; the parsers turn it into a rejection. */
internal class StatementRejection(val problem: StatementProblem) : Exception()

internal fun reject(problem: StatementProblem): Nothing = throw StatementRejection(problem)

/**
 * One transaction row of a CSV or PDF statement, read but not yet checked against its
 * neighbours.
 */
internal class StatementRow(
    /** Where the row is, for [StatementProblem]s: the CSV record number, or the PDF transaction number. */
    val number: Int,
    val date: LocalDate,
    val description: String,
    /** Never negative; [direction] carries the sign. */
    val amount: Money,
    val direction: Direction,
    val refNo: String?,
    /** The running balance after this row, as money held (see `BalanceSemantics`). */
    val balance: Money?,
) {
    /** Credits positive, debits negative. */
    val signed: Money get() = if (direction == Direction.DEBIT) -amount else amount
}

/**
 * Balances a statement prints outside its transaction rows (an `OPENING BALANCE` row, a
 * `Balance B/F` line, a summary box), as money held.
 */
internal data class PrintedBalances(
    val opening: Money? = null,
    val closing: Money? = null,
    /** The date printed on the opening balance row, which starts the period. */
    val openingDate: LocalDate? = null,
    /** The date printed on the closing balance row, which ends the period. */
    val closingDate: LocalDate? = null,
)

internal fun Direction.opposite(): Direction = if (this == Direction.DEBIT) Direction.CREDIT else Direction.DEBIT

internal fun magnitude(amount: Money): Money = if (amount.isNegative) -amount else amount

/** `Dr`, `Debit`, `Withdrawal`… or `Cr`, `Credit`, `Deposit`…; `null` for anything else. */
internal fun indicator(text: String): Direction? = when (normalizeLabel(text)) {
    in DEBIT_INDICATORS -> Direction.DEBIT
    in CREDIT_INDICATORS -> Direction.CREDIT
    else -> null
}

/** Lowercase, with punctuation and repeated spaces collapsed: `Chq./Ref.No.` → `chq ref no`. */
internal fun normalizeLabel(text: String): String = text.lowercase().replace(NON_ALPHANUMERIC, " ").trim()

private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")
private val DEBIT_INDICATORS = setOf("dr", "d", "debit", "withdrawal", "w", "db")
private val CREDIT_INDICATORS = setOf("cr", "c", "credit", "deposit")

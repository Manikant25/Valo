package com.manikant.valo.capture.statements

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Statement

/** The outcome of reading one statement file. Nothing reaches the ledger unless it is [Imported]. */
sealed interface StatementImportResult {

    /** Read completely, and opening + credits − debits = closing. */
    data class Imported(val statement: Statement) : StatementImportResult

    data class Rejected(val problem: StatementProblem) : StatementImportResult
}

/**
 * Why a statement was rejected. For CSV, `row` numbers count records from 1, header and preamble
 * included, so they match the row numbers a spreadsheet app shows for files without line breaks
 * inside cells. For PDF, they count transaction rows from 1 in the order the file prints them.
 */
sealed interface StatementProblem {

    /** The PDF is password-protected and no password was given. Ask for it and try again. */
    data object NeedsPassword : StatementProblem

    /** The password given doesn't open the PDF. */
    data object WrongPassword : StatementProblem

    /** The PDF has no text, which means it is a scan or a photo; there is no OCR. */
    data object NoText : StatementProblem

    /**
     * This device can't read PDF text: it needs Android 15, or Android 11–14 with the system
     * PDF update (SDK extension 13). The user can export the statement as CSV instead.
     */
    data object PdfNotSupported : StatementProblem

    /** The PDF has text, but no statement table this importer recognises. */
    data object UnsupportedLayout : StatementProblem

    /** No row has every mapped column; the mapping is wrong or this isn't a statement. */
    data class HeaderNotFound(val missingColumns: List<String>) : StatementProblem

    data class BadDate(val row: Int, val text: String) : StatementProblem

    data class BadAmount(val row: Int, val column: String, val text: String) : StatementProblem

    /** Both the debit and the credit column have an amount, or neither has. */
    data class AmbiguousAmount(val row: Int) : StatementProblem

    /** A `Dr`/`Cr` column value that is neither. */
    data class BadIndicator(val row: Int, val text: String) : StatementProblem

    /** A transaction-like row after the table had ended (a row whose date cell wasn't a date). */
    data class RowAfterTable(val row: Int) : StatementProblem

    /**
     * The file ends in the middle of a row (at [row]): a cell is cut off, or a quote is never
     * closed. An amount cut short ("2,0" of "2,000.00") would import as the wrong amount.
     */
    data class CutShort(val row: Int) : StatementProblem

    /**
     * Rows after the last running balance (from [row] on) that no printed closing balance checks:
     * a misread or missing amount there would go unnoticed.
     */
    data class Unchecked(val row: Int) : StatementProblem

    /** The running balance doesn't follow from the amounts in either row order. */
    data class RunningBalanceBroken(val row: Int) : StatementProblem

    data object NoTransactions : StatementProblem

    /** No balance column and no opening and closing balances given: the statement can't be checked. */
    data object BalancesUnknown : StatementProblem

    /** Opening + credits − debits ≠ closing: something was read wrongly. */
    data class DoesNotBalance(val expectedClosing: Money, val closing: Money) : StatementProblem

    /** The file is larger than the importer reads. */
    data class TooLarge(val limitBytes: Long) : StatementProblem

    /** The file couldn't be opened, or isn't UTF-8 text (CSV) or a valid PDF. */
    data object Unreadable : StatementProblem
}

package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.capture.statements.table.StatementAssembler
import com.manikant.valo.capture.statements.table.StatementRejection
import com.manikant.valo.capture.statements.table.reject
import com.manikant.valo.core.common.digest.Sha256
import com.manikant.valo.core.model.Statement

/**
 * Turns the text of a PDF statement (one string per page, lines in reading order) into a
 * [Statement]. Plain Kotlin: the text comes from whichever extractor the device has.
 *
 * Extracted text keeps words and lines but not columns, so the layout is read from the content:
 * rows start with a date and end with amounts that have two decimals, the header says where the
 * reference sits and whether there is a running balance, and the running balance says whether a
 * lone amount was a debit or a credit ([PdfDirections]). Opening and closing balances come from
 * dated balance rows or labelled lines (`Opening Balance`, `Total Amount Due`, `Balance B/F`), the
 * period from a `Statement period … to …` line. Then the statement goes through the same checks as
 * a CSV ([StatementAssembler]).
 *
 * Not read: amounts without decimals, scanned pages (no OCR), summary tables whose labels and
 * values sit on different lines.
 *
 * The statement id is a hash of the extracted text, so the same statement downloaded twice (with
 * a fresh encryption each time) gets the same id.
 */
internal object PdfStatementTextParser {

    fun parse(pages: List<String>, options: StatementImportOptions = StatementImportOptions()): StatementImportResult =
        try {
            StatementImportResult.Imported(read(pages, options))
        } catch (rejection: StatementRejection) {
            StatementImportResult.Rejected(rejection.problem)
        }

    private fun read(pages: List<String>, options: StatementImportOptions): Statement {
        val lines = PdfTextLines.lines(pages)
        if (lines.isEmpty()) reject(StatementProblem.NoText)
        val reader = PdfLineReader(options.currency)
        val layout = PdfTableLayout.find(lines, reader::hasData)
        val semantics: BalanceSemantics = options.balanceSemantics
        val table = PdfTableReader(layout, reader, semantics, PdfTextLines.furniture(lines)).read(lines)
        val printed = table.printed
        if (table.rows.isEmpty() && layout == PdfTableLayout.UNKNOWN && printed.opening == null) {
            reject(StatementProblem.UnsupportedLayout)
        }
        val opening = options.openingBalance?.let(semantics::held) ?: printed.opening
        val rows = PdfDirections.resolve(table.rows.map { it.build(layout, semantics) }, opening, semantics)
        return StatementAssembler.assemble(
            rows,
            printed,
            options,
            statementId = Sha256.hex(pages.joinToString(PAGE_BREAK)),
        )
    }

    private const val PAGE_BREAK = "\u000C"
}

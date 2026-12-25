package com.manikant.valo.capture.statements

import com.manikant.valo.capture.statements.csv.CsvReader
import com.manikant.valo.capture.statements.csv.CsvStatementFormat
import com.manikant.valo.capture.statements.csv.CsvStatementParser
import com.manikant.valo.capture.statements.csv.StatementDates
import com.manikant.valo.capture.statements.pdf.PdfLineReader
import com.manikant.valo.capture.statements.pdf.PdfStatementTextParser
import com.manikant.valo.capture.statements.pdf.PdfTableLayout
import com.manikant.valo.capture.statements.pdf.PdfTextLines
import com.manikant.valo.capture.statements.table.BalanceLabels
import com.manikant.valo.core.common.money.Currency

/**
 * A statement file read into memory (a CSV's text, a PDF's extracted text), so it can be parsed
 * again as an account's or a card's without opening the file or asking for its password again.
 * [printed] is the account or card it says it belongs to. Kept in memory only.
 */
class StatementFile private constructor(private val csv: String?, private val pdfPages: List<String>?) {

    /** The number and kind of account the file prints, read outside its transaction rows. */
    val printed: PrintedAccount by lazy { if (csv != null) csvPrinted(csv) else pdfPrinted(pdfPages.orEmpty()) }

    /** Parses the statement; [StatementImportOptions.balanceSemantics] says whether it is an account's or a card's. */
    fun parse(options: StatementImportOptions): StatementImportResult = if (csv != null) {
        CsvStatementParser.parse(csv, options = options)
    } else {
        PdfStatementTextParser.parse(pdfPages.orEmpty(), options)
    }

    companion object {
        fun csv(text: String): StatementFile = StatementFile(text, null)

        /** One string per page, lines in reading order. */
        fun pdf(pages: List<String>): StatementFile = StatementFile(null, pages)

        /**
         * The number above the header; the type from there, the balance rows and the rows after
         * the last dated one (not from other rows: a narration like `CREDIT CARD PAYMENT` is about
         * another account).
         */
        private fun csvPrinted(text: String): PrintedAccount {
            val records = CsvReader.read(text)
            val header = records.take(HEADER_SEARCH_ROWS).indexOfFirst { CsvStatementFormat.detect(it) != null }
            if (header < 0) return PrintedAccountReader.read(records.take(HEADER_SEARCH_ROWS).map(::line))
            val lastDated = records.indexOfLast { record -> record.any { StatementDates.parse(it) != null } }
            val summary = records.drop(header + 1).filterIndexed { index, record ->
                index + header + 1 > lastDated || record.any { BalanceLabels.kind(it) != null }
            }
            return PrintedAccountReader.read(records.take(header).map(::line), summary.map(::line))
        }

        /** The number above the first row; the type from there and the lines after the last row. */
        private fun pdfPrinted(pages: List<String>): PrintedAccount {
            val lines = PdfTextLines.lines(pages)
            // Only to tell rows from other lines: the amounts aren't read here.
            val reader = PdfLineReader(Currency.INR)
            val layout = PdfTableLayout.find(lines, reader::hasData)
            fun isRow(text: String) = reader.row(text, layout.maxAmounts) != null || reader.rowStart(text) != null
            val firstRow = lines.indexOfFirst { isRow(it.text) }
            val lastRow = lines.indexOfLast { isRow(it.text) }
            val above = if (firstRow < 0) lines else lines.take(firstRow)
            val below = if (lastRow < 0) emptyList() else lines.drop(lastRow + 1)
            return PrintedAccountReader.read(above.map { it.text }, below.map { it.text })
        }

        private fun line(record: List<String>): String = record.joinToString(" ") { it.trim() }.trim()

        private const val HEADER_SEARCH_ROWS = 40
    }
}

/** A statement file opened, or why it couldn't be (unreadable, too large, locked, no text). */
sealed interface StatementFileRead {
    class Opened(val file: StatementFile) : StatementFileRead

    class Failed(val problem: StatementProblem) : StatementFileRead
}

package com.manikant.valo.capture.statements.fixtures

import com.manikant.valo.capture.statements.csv.CsvReader
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.MoneyParser
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.encryption.AccessPermission
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * Renders a v1 generator statement CSV as the PDF an issuer would send, in one of the
 * [StatementPdfLayout]s. Test-only (Apache PDFBox, Apache-2.0); fixtures are generated in memory
 * by the tests, so no binary is committed.
 *
 * Cells are drawn one after another, row by row (date, every line of the narration, then the
 * other cells), as report generators do. Text extracted in drawing order therefore puts a wrapped
 * narration's lines before the row's amounts; sorted by position, after them.
 */
class StatementPdfWriter(
    private val layout: StatementPdfLayout,
    /** Rows per page; small values make multi-page statements. */
    private val rowsPerPage: Int = 12,
    /** Added to the printed closing balance, to make a statement that doesn't balance. */
    private val closingError: Long = 0,
) {
    fun write(statement: V1Statement): ByteArray {
        val month = Month.parse(statement.csv).withClosingError(closingError)
        val table = table(statement, month)
        val pages = table.rows.chunked(rowsPerPage).ifEmpty { listOf(emptyList()) }
        return PDDocument().use { document ->
            pages.forEachIndexed { index, rows ->
                val page = PDPage(PDRectangle.A4)
                document.addPage(page)
                val first = index == 0
                val last = index == pages.lastIndex
                PDPageContentStream(document, page).use { stream ->
                    Page(stream).draw(table, rows, first, last, footer = "Page ${index + 1} of ${pages.size}")
                }
            }
            layout.password?.let { password ->
                val policy = StandardProtectionPolicy("owner-$password", password, AccessPermission())
                policy.encryptionKeyLength = layout.keyLength
                document.protect(policy)
            }
            ByteArrayOutputStream().also(document::save).toByteArray()
        }
    }

    /** One row of the CSV: amounts in paise, balance as printed (owed for cards and BNPL). */
    data class Row(
        val date: String,
        val narration: String,
        val ref: String,
        val debit: Long?,
        val credit: Long?,
        val balance: Long,
    )

    class Month(val opening: Row, val closing: Row, val rows: List<Row>) {
        fun withClosingError(error: Long) = Month(opening, closing.copy(balance = closing.balance + error), rows)

        companion object {
            fun parse(csv: String): Month {
                val records = CsvReader.read(csv).drop(1).filter { it.size >= COLUMNS }
                val rows = records.map { cells ->
                    Row(cells[0], cells[1], cells[2], paise(cells[3]), paise(cells[4]), paise(cells[5]) ?: 0)
                }
                return Month(rows.first(), rows.last(), rows.drop(1).dropLast(1))
            }

            private fun paise(text: String): Long? = text.takeIf { it.isNotBlank() }?.let {
                requireNotNull(MoneyParser.parse(it, Currency.INR)).minor
            }

            private const val COLUMNS = 6
        }
    }

    private class Column(val title: List<String>, val x: Float, val rightAligned: Boolean = false)

    private class Table(
        val issuerLine: String,
        val preamble: List<String>,
        val columns: List<Column>,
        /** Each row's cells, one list of lines per column. */
        val rows: List<List<List<String>>>,
        val trailer: List<String>,
    )

    private fun table(statement: V1Statement, month: Month): Table = when (layout) {
        StatementPdfLayout.KESTREL_BANK -> kestrel(statement, month)
        StatementPdfLayout.ZENORA_BANK -> zenora(statement, month)
        StatementPdfLayout.TIDEWELL_BANK -> tidewell(statement, month)
        StatementPdfLayout.CARD -> card(statement, month)
        StatementPdfLayout.PAY_LATER -> payLater(statement, month)
    }

    private fun kestrel(statement: V1Statement, month: Month) = Table(
        issuerLine = "${statement.issuerName} | Account No: XXXXXXXX${statement.last4}",
        preamble = listOf(
            "Statement of account",
            "Statement period: ${month.opening.date} to ${month.closing.date}",
            "Opening Balance: ${indian(month.opening.balance)}",
        ),
        columns = listOf(
            Column(listOf("Date"), 36f),
            Column(listOf("Narration"), 92f),
            Column(listOf("Chq./Ref.No."), 222f),
            Column(listOf("Withdrawal Amt."), 400f, rightAligned = true),
            Column(listOf("Deposit Amt."), 480f, rightAligned = true),
            Column(listOf("Closing Balance"), 560f, rightAligned = true),
        ),
        rows = month.rows.map { row ->
            listOf(
                listOf(row.date),
                wrap(row.narration, 24),
                listOf(row.ref),
                listOf(row.debit?.let(::indian).orEmpty()),
                listOf(row.credit?.let(::indian).orEmpty()),
                listOf(indian(row.balance)),
            )
        },
        trailer = listOf("Closing Balance: ${indian(month.closing.balance)}"),
    )

    private fun zenora(statement: V1Statement, month: Month): Table {
        fun balance(paise: Long) = indian(abs(paise)) + if (paise < 0) " Dr" else " Cr"
        fun dated(row: Row, label: String) = listOf(
            listOf(row.date),
            listOf(row.date),
            listOf(""),
            listOf(label),
            listOf(""),
            listOf(""),
            listOf(balance(row.balance)),
        )
        return Table(
            issuerLine = "${statement.issuerName} | A/c No XXXX${statement.last4}",
            preamble = listOf(
                "Savings account statement",
                "Statement from ${month.opening.date} to ${month.closing.date}",
            ),
            columns = listOf(
                Column(listOf("Txn", "Date"), 36f),
                Column(listOf("Value", "Date"), 84f),
                Column(listOf("Ref", "No"), 132f),
                Column(listOf("Description"), 214f),
                Column(listOf("Debit"), 430f, rightAligned = true),
                Column(listOf("Credit"), 495f, rightAligned = true),
                Column(listOf("Balance"), 560f, rightAligned = true),
            ),
            rows = listOf(dated(month.opening, "BALANCE B/F")) + month.rows.map { row ->
                listOf(
                    listOf(row.date),
                    listOf(row.date),
                    listOf(row.ref),
                    wrap(row.narration, 26),
                    listOf(row.debit?.let(::indian) ?: "-"),
                    listOf(row.credit?.let(::indian) ?: "-"),
                    listOf(balance(row.balance)),
                )
            } + listOf(dated(month.closing, "BALANCE C/F")),
            trailer = emptyList(),
        )
    }

    private fun tidewell(statement: V1Statement, month: Month) = Table(
        issuerLine = "${statement.issuerName} | Account XXXXXX${statement.last4}",
        preamble = listOf("Account statement", "Statement period: ${month.opening.date} to ${month.closing.date}"),
        columns = listOf(
            Column(listOf("Date"), 36f),
            Column(listOf("Particulars"), 96f),
            Column(listOf("Ref No"), 262f),
            Column(listOf("Amount"), 440f, rightAligned = true),
            Column(listOf("Dr/Cr"), 452f),
            Column(listOf("Balance"), 560f, rightAligned = true),
        ),
        rows = month.rows.reversed().map { row ->
            listOf(
                listOf(row.date),
                wrap(row.narration, 30),
                listOf(row.ref),
                listOf(plain(row.debit ?: row.credit ?: 0)),
                listOf(if (row.debit != null) "DR" else "CR"),
                listOf(plain(row.balance)),
            )
        },
        trailer = listOf(
            "Opening Balance ${plain(month.opening.balance)} Closing Balance ${plain(month.closing.balance)}",
        ),
    )

    private fun card(statement: V1Statement, month: Month): Table {
        fun owed(paise: Long) = if (paise < 0) indian(-paise) + " Cr" else indian(paise)
        val debits = month.rows.sumOf { it.debit ?: 0 }
        val credits = month.rows.sumOf { it.credit ?: 0 }
        val closing = month.closing.balance
        val minimumDue = indian(maxOf(closing, 0) / MINIMUM_DUE_SHARE)
        return Table(
            issuerLine = "${statement.issuerName} Credit Card | Card No: XXXX XXXX XXXX ${statement.last4}",
            preamble = listOf(
                "Statement Period: ${month.opening.date} - ${month.closing.date}",
                "Previous Balance ${owed(month.opening.balance)} Purchases & Charges ${indian(debits)} " +
                    "Payments & Credits ${indian(credits)}",
                "Total Amount Due INR ${owed(closing)} Minimum Amount Due $minimumDue",
            ),
            columns = listOf(
                Column(listOf("Date"), 36f),
                Column(listOf("Transaction Details"), 100f),
                Column(listOf("Ref No"), 300f),
                Column(listOf("Amount (INR)"), 560f, rightAligned = true),
            ),
            rows = month.rows.map { row ->
                listOf(
                    listOf(row.date),
                    wrap(row.narration, 34),
                    listOf(row.ref),
                    listOf(row.debit?.let(::indian) ?: (indian(requireNotNull(row.credit)) + " Cr")),
                )
            },
            trailer = emptyList(),
        )
    }

    private fun payLater(statement: V1Statement, month: Month): Table {
        fun dated(row: Row, label: String) =
            listOf(listOf(row.date), listOf(label), listOf(""), listOf(""), listOf(plain(row.balance)))
        return Table(
            issuerLine = "${statement.issuerName} Pay Later",
            preamble = listOf("Monthly statement", "Statement period: ${month.opening.date} to ${month.closing.date}"),
            columns = listOf(
                Column(listOf("Date"), 36f),
                Column(listOf("Description"), 96f),
                Column(listOf("Ref"), 250f),
                Column(listOf("Amount"), 470f, rightAligned = true),
                Column(listOf("Outstanding"), 560f, rightAligned = true),
            ),
            rows = listOf(dated(month.opening, "OPENING BALANCE")) + month.rows.map { row ->
                listOf(
                    listOf(row.date),
                    wrap(row.narration, 28),
                    listOf(row.ref),
                    listOf(row.debit?.let(::plain) ?: plain(-requireNotNull(row.credit))),
                    listOf(plain(row.balance)),
                )
            } + listOf(dated(month.closing, "CLOSING BALANCE")),
            trailer = emptyList(),
        )
    }

    /** Draws one page: issuer line, preamble (first page), header, rows, trailer (last page), footer. */
    private class Page(private val stream: PDPageContentStream) {
        private var y = TOP

        fun draw(table: Table, rows: List<List<List<String>>>, first: Boolean, last: Boolean, footer: String) {
            line(table.issuerLine)
            if (first) table.preamble.forEach(::line)
            y -= GAP
            // A wrapped header is drawn line by line, as one text run per title line.
            val headerLines = table.columns.maxOf { it.title.size }
            for (lineIndex in 0 until headerLines) {
                table.columns.forEach { column -> column.title.getOrNull(lineIndex)?.let { cell(column, it, y) } }
                y -= LEADING
            }
            rows.forEach { row ->
                table.columns.zip(row).forEach { (column, lines) ->
                    lines.forEachIndexed { lineIndex, text -> cell(column, text, y - lineIndex * LEADING) }
                }
                y -= LEADING * row.maxOf { it.size } + ROW_GAP
            }
            if (last) table.trailer.forEach(::line)
            y = FOOTER
            line("This is a computer generated statement and does not require a signature.")
            line(footer)
        }

        private fun line(text: String) {
            text(text, LEFT, y)
            y -= LEADING
        }

        private fun cell(column: Column, text: String, at: Float) {
            if (text.isEmpty()) return
            val x = if (column.rightAligned) column.x - FONT.getStringWidth(text) / FONT_UNITS * SIZE else column.x
            text(text, x, at)
        }

        private fun text(text: String, x: Float, at: Float) {
            stream.beginText()
            stream.setFont(FONT, SIZE)
            stream.newLineAtOffset(x, at)
            stream.showText(text)
            stream.endText()
        }
    }

    companion object {
        private val FONT = PDType1Font(Standard14Fonts.FontName.HELVETICA)
        private const val FONT_UNITS = 1000f
        private const val SIZE = 7f
        private const val LEADING = 9f
        private const val ROW_GAP = 3f
        private const val GAP = 6f
        private const val LEFT = 36f
        private const val TOP = 800f
        private const val FOOTER = 50f
        private const val MINIMUM_DUE_SHARE = 20

        /**
         * Wraps at spaces within [width] characters. A word longer than the column breaks after
         * its last `/`, `@`, `-` or `_` that fits, like report generators do, or overflows.
         */
        fun wrap(text: String, width: Int): List<String> {
            val lines = mutableListOf<String>()
            var current = ""
            text.split(' ').forEach { word ->
                if (current.isNotEmpty() && current.length + 1 + word.length > width) {
                    lines += current
                    current = ""
                }
                var rest = word
                var cut = if (current.isEmpty()) breakAt(rest, width) else -1
                while (cut > 0) {
                    lines += rest.substring(0, cut + 1)
                    rest = rest.substring(cut + 1)
                    cut = breakAt(rest, width)
                }
                current = if (current.isEmpty()) rest else "$current $rest"
            }
            return lines + current
        }

        /** Where a word too long for the column can break: after its last `/`, `@`, `-` or `_` that fits. */
        private fun breakAt(word: String, width: Int): Int =
            if (word.length <= width) -1 else word.substring(0, width).indexOfLast { it in "/@-_" }

        /** `1,56,300.00`, with a minus for negative amounts. */
        fun indian(paise: Long): String {
            val digits = (abs(paise) / 100).toString()
            val grouped = if (digits.length <= 3) {
                digits
            } else {
                digits.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + digits.takeLast(3)
            }
            return (if (paise < 0) "-" else "") + grouped + ".%02d".format(abs(paise) % 100)
        }

        /** `156300.00`. */
        fun plain(paise: Long): String =
            (if (paise < 0) "-" else "") + "%d.%02d".format(abs(paise) / 100, abs(paise) % 100)
    }
}

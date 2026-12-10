package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.capture.statements.csv.CsvStatementParser
import com.manikant.valo.capture.statements.fixtures.PdfBoxTextExtractor
import com.manikant.valo.capture.statements.fixtures.StatementPdfLayout
import com.manikant.valo.capture.statements.fixtures.StatementPdfWriter
import com.manikant.valo.capture.statements.fixtures.V1Statement
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Statement
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * CSV → PDF → importer: every v1 statement, rendered in its issuer's layout, imports to exactly
 * the statement its CSV imports to. Text is extracted both in drawing order (like PDFium) and
 * sorted by position.
 */
class PdfRoundTripTest {

    private val drawingOrder = PdfBoxTextExtractor(sortByPosition = false)
    private val sorted = PdfBoxTextExtractor(sortByPosition = true)

    private fun csvStatement(statement: V1Statement): Statement =
        when (val result = CsvStatementParser.parse(statement.csv, options = statement.options)) {
            is StatementImportResult.Imported -> result.statement
            is StatementImportResult.Rejected -> fail("$statement CSV rejected: ${result.problem}") as Nothing
        }

    private fun import(
        pdf: ByteArray,
        statement: V1Statement,
        extractor: PdfTextExtractor = drawingOrder,
        password: String? = StatementPdfLayout.of(statement).password,
    ): StatementImportResult = when (val text = extractor.extract(pdf, password?.toCharArray())) {
        is PdfText.Pages -> PdfStatementTextParser.parse(text.pages, statement.options)
        is PdfText.Failed -> StatementImportResult.Rejected(text.problem)
    }

    private fun pdfStatement(result: StatementImportResult, label: String): Statement = when (result) {
        is StatementImportResult.Imported -> result.statement
        is StatementImportResult.Rejected -> fail("$label rejected: ${result.problem}") as Nothing
    }

    /** What a card statement without a running balance can carry: everything but the balance after each line. */
    private fun withoutRunningBalance(statement: Statement) = statement.copy(
        id = "",
        lines = statement.lines.map { it.copy(id = "", balanceAfter = null) },
    )

    @Test
    fun `every v1 statement imports from its PDF exactly as from its CSV`() {
        val imported = mutableMapOf<StatementPdfLayout, Int>()
        V1Statement.all.forEach { statement ->
            val layout = StatementPdfLayout.of(statement)
            val pdf = StatementPdfWriter(layout).write(statement)
            val expected = csvStatement(statement)
            listOf("drawing order" to drawingOrder, "sorted" to sorted).forEach { (order, extractor) ->
                val label = "$statement ($layout, $order)"
                val actual = pdfStatement(import(pdf, statement, extractor), label)
                if (layout == StatementPdfLayout.CARD) {
                    assertEquals(label, withoutRunningBalance(expected), withoutRunningBalance(actual))
                } else {
                    assertEquals(label, expected.copy(id = ""), actual.copy(id = ""))
                }
            }
            imported[layout] = (imported[layout] ?: 0) + 1
        }
        println("PDF round trip, statements per layout (each read in two text orders): $imported")
        assertEquals(StatementPdfLayout.entries.toSet(), imported.keys)
    }

    @Test
    fun `long statements span pages and wrapped narrations come back whole`() {
        val statement = V1Statement.all.filter { StatementPdfLayout.of(it) == StatementPdfLayout.KESTREL_BANK }
            .maxBy { it.lineCount }
        val pdf = StatementPdfWriter(StatementPdfLayout.KESTREL_BANK, rowsPerPage = 5).write(statement)
        val pages = (sorted.extract(pdf, "ASHA1503".toCharArray()) as PdfText.Pages).pages
        assertTrue("expected several pages, got ${pages.size}", pages.size >= 3)
        val longest = csvStatement(statement).lines.maxBy { it.description.length }
        assertTrue("expected a wrapped narration", longest.description.length > 24)

        val actual = pdfStatement(import(pdf, statement), "$statement")
        assertEquals(csvStatement(statement).copy(id = ""), actual.copy(id = ""))
    }

    @Test
    fun `an encrypted statement needs its password`() {
        val statement = V1Statement.all.first { StatementPdfLayout.of(it) == StatementPdfLayout.KESTREL_BANK }
        val pdf = StatementPdfWriter(StatementPdfLayout.KESTREL_BANK).write(statement)

        assertEquals(rejected(StatementProblem.NeedsPassword), import(pdf, statement, password = null))
        assertEquals(rejected(StatementProblem.NeedsPassword), import(pdf, statement, password = ""))
        assertEquals(rejected(StatementProblem.WrongPassword), import(pdf, statement, password = "ASHA1504"))
        pdfStatement(import(pdf, statement, password = "ASHA1503"), "$statement")
    }

    @Test
    fun `every encrypted layout is encrypted, the others open without a password`() {
        StatementPdfLayout.entries.forEach { layout ->
            val statement = V1Statement.all.first { StatementPdfLayout.of(it) == layout }
            val pdf = StatementPdfWriter(layout).write(statement)
            val withoutPassword = drawingOrder.extract(pdf, password = null)
            if (layout.password == null) {
                assertTrue("$layout", withoutPassword is PdfText.Pages)
            } else {
                assertEquals("$layout", StatementProblem.NeedsPassword, (withoutPassword as PdfText.Failed).problem)
            }
        }
    }

    @Test
    fun `a PDF whose closing balance doesn't follow is rejected`() {
        StatementPdfLayout.entries.forEach { layout ->
            val statement = V1Statement.all.first { StatementPdfLayout.of(it) == layout && it.lineCount > 0 }
            val pdf = StatementPdfWriter(layout, closingError = 1).write(statement)
            val problem = (import(pdf, statement) as? StatementImportResult.Rejected)?.problem
            when (layout) {
                // No running balance: only the totals can disagree.
                StatementPdfLayout.CARD -> assertTrue("$layout: $problem", problem is StatementProblem.DoesNotBalance)

                // The printed closing balance contradicts the last running balance.
                else -> assertTrue("$layout: $problem", problem is StatementProblem.RunningBalanceBroken)
            }
        }
    }

    @Test
    fun `a card statement's totals are checked against its summary`() {
        val statement = V1Statement.all.first {
            StatementPdfLayout.of(it) == StatementPdfLayout.CARD && it.lineCount > 0
        }
        // One paisa more owed is one paisa less held.
        val pdf = StatementPdfWriter(StatementPdfLayout.CARD, closingError = 1).write(statement)
        val expected = Money(statement.heldClosingPaise, Currency.INR)
        val printed = Money(statement.heldClosingPaise - 1, Currency.INR)
        assertEquals(rejected(StatementProblem.DoesNotBalance(expected, printed)), import(pdf, statement))
    }

    @Test
    fun `a PDF without text is a scan`() {
        val scan = PDDocument().use { document ->
            val page = PDPage()
            document.addPage(page)
            PDPageContentStream(document, page).use { stream ->
                stream.addRect(36f, 36f, 200f, 100f)
                stream.fill()
            }
            ByteArrayOutputStream().also(document::save).toByteArray()
        }
        val text = drawingOrder.extract(scan, password = null) as PdfText.Pages
        assertEquals(rejected(StatementProblem.NoText), PdfStatementTextParser.parse(text.pages))
    }

    @Test
    fun `a file that isn't a PDF is unreadable`() {
        assertEquals(
            StatementProblem.Unreadable,
            (drawingOrder.extract("Date,Narration\n".toByteArray(), password = null) as PdfText.Failed).problem,
        )
    }

    private fun rejected(problem: StatementProblem) = StatementImportResult.Rejected(problem)
}

package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.capture.statements.csv.CsvStatementParser
import com.manikant.valo.capture.statements.fixtures.PdfBoxTextExtractor
import com.manikant.valo.capture.statements.fixtures.StatementPdfLayout
import com.manikant.valo.capture.statements.fixtures.StatementPdfWriter
import com.manikant.valo.capture.statements.fixtures.V1Statement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The one committed PDF: the encrypted statement the on-device test decrypts with the platform
 * renderer (`src/androidTest`). Run with `VALO_WRITE_PDF_FIXTURES=1` to regenerate it; otherwise
 * this checks that the committed file is still what the generator makes of its v1 statement.
 */
class DeviceFixtureTest {

    @Test
    fun `the on-device fixture is the encrypted Kestrel statement of its v1 month`() {
        val statement = V1Statement.all.first { it.id == STATEMENT_ID }
        val layout = StatementPdfLayout.KESTREL_BANK
        val file = File(ASSET)
        if (System.getenv("VALO_WRITE_PDF_FIXTURES") == "1") {
            file.writeBytes(StatementPdfWriter(layout, rowsPerPage = ROWS_PER_PAGE).write(statement))
        }
        val pdf = file.readBytes()
        assertTrue("keep the committed fixture small: ${pdf.size} bytes", pdf.size < MAX_BYTES)

        val extractor = PdfBoxTextExtractor(sortByPosition = false)
        assertEquals(StatementProblem.NeedsPassword, (extractor.extract(pdf, null) as PdfText.Failed).problem)
        val pages = (extractor.extract(pdf, layout.password?.toCharArray()) as PdfText.Pages).pages
        assertTrue("expected a multi-page fixture", pages.size > 1)

        val fromPdf = (
            PdfStatementTextParser.parse(
                pages,
                statement.options,
            ) as StatementImportResult.Imported
            ).statement
        val fromCsv = (
            CsvStatementParser.parse(
                statement.csv,
                options = statement.options,
            ) as StatementImportResult.Imported
            ).statement
        assertEquals(fromCsv.copy(id = ""), fromPdf.copy(id = ""))
    }

    private companion object {
        /** Kept in step with `PlatformPdfTextExtractorTest` in `src/androidTest`. */
        const val STATEMENT_ID = "fam-kst-sav-2026-01"
        const val ASSET = "src/androidTest/assets/statement-kestrel-aes256.pdf"
        const val ROWS_PER_PAGE = 6
        const val MAX_BYTES = 16 * 1024
    }
}

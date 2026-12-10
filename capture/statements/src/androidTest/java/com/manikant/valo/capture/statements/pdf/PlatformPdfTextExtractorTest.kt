package com.manikant.valo.capture.statements.pdf

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.manikant.valo.capture.statements.PdfStatementImporter
import com.manikant.valo.capture.statements.StatementImportOptions
import com.manikant.valo.capture.statements.StatementImportResult
import com.manikant.valo.capture.statements.StatementProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Decrypts and reads a statement with the platform renderer, on a device with Android 15, or 11–14
 * with SDK extension S ≥ 13 (skipped elsewhere). The fixture is the encrypted Kestrel statement of
 * the v1 month `fam-kst-sav-2026-01`, written by the JVM `DeviceFixtureTest`.
 */
@RunWith(AndroidJUnit4::class)
class PlatformPdfTextExtractorTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val extractor = PlatformPdfTextExtractor()
    private val pdf = instrumentation.context.assets.open("statement-kestrel-aes256.pdf").use { it.readBytes() }

    @Before
    fun platformCanReadPdfText() {
        assumeTrue("needs Android 15, or SDK extension S 13", extractor.isSupported)
    }

    @Test
    fun aProtectedStatementNeedsItsPassword() {
        assertEquals(StatementProblem.NeedsPassword, (extractor.extract(pdf, null) as PdfText.Failed).problem)
        assertEquals(
            StatementProblem.WrongPassword,
            (extractor.extract(pdf, "ASHA1504".toCharArray()) as PdfText.Failed).problem,
        )
    }

    @Test
    fun theRightPasswordGivesEveryPagesText() {
        val pages = (extractor.extract(pdf, PASSWORD.toCharArray()) as PdfText.Pages).pages
        assertTrue("expected several pages, got ${pages.size}", pages.size > 1)
        assertTrue(pages.first().contains("Kestrel Bank"))
    }

    @Test
    fun theImporterReadsThePickedFileWithThePassword() = runBlocking {
        val file = File(instrumentation.targetContext.cacheDir, "statement.pdf").apply { writeBytes(pdf) }
        try {
            val importer = PdfStatementImporter(instrumentation.targetContext, Dispatchers.IO)
            val uri = Uri.fromFile(file)
            val options = StatementImportOptions(instrumentLast4 = "8535")

            assertEquals(
                StatementImportResult.Rejected(StatementProblem.NeedsPassword),
                importer.import(uri, null, options),
            )
            val password = PASSWORD.toCharArray()
            val statement = (importer.import(uri, password, options) as StatementImportResult.Imported).statement
            password.fill('\u0000')

            assertEquals(OPENING_PAISE, statement.openingBalance.minor)
            assertEquals(CLOSING_PAISE, statement.closingBalance.minor)
            assertEquals(LINES, statement.lines.size)
            assertTrue(statement.balances)
        } finally {
            file.delete()
        }
    }

    @Test
    fun aFileThatIsNotAPdfIsUnreadable() {
        val problem = (extractor.extract("Date,Narration\n".toByteArray(), null) as PdfText.Failed).problem
        assertEquals(StatementProblem.Unreadable, problem)
    }

    private companion object {
        const val PASSWORD = "ASHA1503"

        /** From `evals/fixtures/v1/family/statements.json`, `fam-kst-sav-2026-01`. */
        const val OPENING_PAISE = 6_430_000L
        const val CLOSING_PAISE = 9_502_497L
        const val LINES = 11
    }
}

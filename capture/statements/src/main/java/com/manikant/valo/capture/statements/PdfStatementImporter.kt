package com.manikant.valo.capture.statements

import android.content.Context
import android.net.Uri
import com.manikant.valo.capture.statements.pdf.PdfStatementTextParser
import com.manikant.valo.capture.statements.pdf.PdfText
import com.manikant.valo.capture.statements.pdf.PdfTextExtractor
import com.manikant.valo.capture.statements.pdf.PlatformPdfTextExtractor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Imports a PDF statement the user picked with the system file picker, password-protected or not.
 * Indian banks usually protect statements with the date of birth or part of the PAN.
 *
 * The flow for the import screen: call [import] without a password; on
 * [StatementProblem.NeedsPassword] ask for it and call again; on [StatementProblem.WrongPassword]
 * ask again. On [StatementProblem.PdfNotSupported] (see [isSupported]) or
 * [StatementProblem.NoText] (a scan), suggest the bank's CSV export.
 *
 * The file is read whole into memory, up to [MAX_BYTES], and never written to disk. The text is
 * read by [PlatformPdfTextExtractor] and parsed by [PdfStatementTextParser]; the statement then
 * goes through the same checks as a CSV, including opening + credits − debits = closing.
 */
class PdfStatementImporter(context: Context, private val ioDispatcher: CoroutineDispatcher) {

    private val contentResolver = context.contentResolver
    private val extractor: PdfTextExtractor = PlatformPdfTextExtractor()

    /** Whether this device can read PDF text (Android 15, or 11–14 with the system PDF update). */
    val isSupported: Boolean get() = extractor.isSupported

    /**
     * Imports the statement at [uri]. [password] is used for this call only: it is never stored
     * or logged, and the caller should clear the array afterwards (`password.fill('\u0000')`).
     * Pass [StatementImportOptions.balanceSemantics] = [BalanceSemantics.OWED] for card and BNPL
     * statements.
     */
    suspend fun import(
        uri: Uri,
        password: CharArray? = null,
        options: StatementImportOptions = StatementImportOptions(),
    ): StatementImportResult = when (val opened = open(uri, password)) {
        is StatementFileRead.Opened -> opened.file.parse(options)
        is StatementFileRead.Failed -> StatementImportResult.Rejected(opened.problem)
    }

    /**
     * Reads the text of the PDF at [uri] into memory, to find the account it prints and parse it
     * ([StatementFile]) without the password again. [password] is used as in [import].
     */
    suspend fun open(uri: Uri, password: CharArray? = null): StatementFileRead = withContext(ioDispatcher) {
        if (!extractor.isSupported) return@withContext StatementFileRead.Failed(StatementProblem.PdfNotSupported)
        when (val file = FileBytes.read(contentResolver, uri, MAX_BYTES)) {
            is FileBytes.Failed -> StatementFileRead.Failed(file.problem)

            is FileBytes.Read -> try {
                when (val text = extractor.extract(file.bytes, password)) {
                    is PdfText.Pages -> StatementFileRead.Opened(StatementFile.pdf(text.pages))
                    is PdfText.Failed -> StatementFileRead.Failed(text.problem)
                }
            } finally {
                // The statement itself is sensitive too; don't leave a copy for the garbage collector.
                file.bytes.fill(0)
            }
        }
    }

    companion object {
        /** 20 MB: statements with logos and a year of pages stay well below this. */
        const val MAX_BYTES = 20 * 1024 * 1024
    }
}

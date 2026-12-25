package com.manikant.valo.capture.statements

import android.content.Context
import android.net.Uri
import com.manikant.valo.capture.statements.csv.CsvStatementFormat
import com.manikant.valo.capture.statements.csv.CsvStatementParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Imports a CSV statement the user picked with the system file picker (no storage permission).
 * PDF statements go through [PdfStatementImporter].
 *
 * Reading happens on [ioDispatcher]. The file is read whole, up to [MAX_BYTES], and must be UTF-8
 * (with or without a byte-order mark), which is what bank portals and spreadsheet apps export.
 */
class StatementImporter(context: Context, private val ioDispatcher: CoroutineDispatcher) {

    private val contentResolver = context.contentResolver

    suspend fun importCsv(
        uri: Uri,
        format: CsvStatementFormat? = null,
        options: StatementImportOptions = StatementImportOptions(),
    ): StatementImportResult = withContext(ioDispatcher) {
        when (val text = readText(uri)) {
            is FileText.Read -> CsvStatementParser.parse(text.text, format, options)
            is FileText.Failed -> StatementImportResult.Rejected(text.problem)
        }
    }

    /** Reads the CSV at [uri] into memory, to find the account it prints and parse it ([StatementFile]). */
    suspend fun openCsv(uri: Uri): StatementFileRead = withContext(ioDispatcher) {
        when (val text = readText(uri)) {
            is FileText.Read -> StatementFileRead.Opened(StatementFile.csv(text.text))
            is FileText.Failed -> StatementFileRead.Failed(text.problem)
        }
    }

    /** The detected column mapping, for the import screen to show and let the user correct. */
    suspend fun detectCsvFormat(uri: Uri): CsvStatementFormat? = withContext(ioDispatcher) {
        (readText(uri) as? FileText.Read)?.let { CsvStatementParser.detect(it.text) }
    }

    private sealed interface FileText {
        class Read(val text: String) : FileText
        class Failed(val problem: StatementProblem) : FileText
    }

    private fun readText(uri: Uri): FileText = when (val file = FileBytes.read(contentResolver, uri, MAX_BYTES)) {
        is FileBytes.Failed -> FileText.Failed(file.problem)

        is FileBytes.Read -> try {
            FileText.Read(decodeUtf8(file.bytes))
        } catch (_: CharacterCodingException) {
            FileText.Failed(StatementProblem.Unreadable)
        }
    }

    /** Strict UTF-8: a file in another encoding is rejected rather than read with replacement characters. */
    private fun decodeUtf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()

    companion object {
        /** 5 MB: years of a busy account's CSV. Larger files are almost certainly not a statement. */
        const val MAX_BYTES = 5 * 1024 * 1024
    }
}

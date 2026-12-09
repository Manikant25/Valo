package com.manikant.valo.capture.statements

import android.content.Context
import android.net.Uri
import com.manikant.valo.capture.statements.csv.CsvStatementFormat
import com.manikant.valo.capture.statements.csv.CsvStatementParser
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * Imports a statement file the user picked with the system file picker (no storage permission).
 * CSV only for now; password-protected PDF comes later.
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

    /** The detected column mapping, for the import screen to show and let the user correct. */
    suspend fun detectCsvFormat(uri: Uri): CsvStatementFormat? = withContext(ioDispatcher) {
        (readText(uri) as? FileText.Read)?.let { CsvStatementParser.detect(it.text) }
    }

    private sealed interface FileText {
        class Read(val text: String) : FileText
        class Failed(val problem: StatementProblem) : FileText
    }

    private fun readText(uri: Uri): FileText = try {
        val bytes = contentResolver.openInputStream(uri)?.use { readAtMost(it, MAX_BYTES + 1) }
        when {
            bytes == null -> FileText.Failed(StatementProblem.Unreadable)
            bytes.size > MAX_BYTES -> FileText.Failed(StatementProblem.TooLarge(MAX_BYTES.toLong()))
            else -> FileText.Read(decodeUtf8(bytes))
        }
    } catch (_: IOException) {
        // Includes CharacterCodingException: not UTF-8.
        FileText.Failed(StatementProblem.Unreadable)
    } catch (_: SecurityException) {
        // The picker's grant was revoked or the provider refused.
        FileText.Failed(StatementProblem.Unreadable)
    }

    /** Reads up to [limit] bytes; `InputStream.readNBytes` needs API 33. */
    private fun readAtMost(stream: InputStream, limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(CHUNK_BYTES)
        while (out.size() < limit) {
            val read = stream.read(chunk, 0, minOf(chunk.size, limit - out.size()))
            if (read < 0) break
            out.write(chunk, 0, read)
        }
        return out.toByteArray()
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
        private const val CHUNK_BYTES = 64 * 1024
    }
}

package com.manikant.valo.core.data.receipt

import android.content.Context
import android.net.Uri
import android.os.Build
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Reads a receipt photo's text on the phone (#304, phase 2). The photo never leaves it: the
 * reader is bundled in the app, and its usage-stats uploader is unregistered.
 */
fun interface ReceiptTextReader {
    suspend fun read(image: Uri): ReceiptText
}

sealed interface ReceiptText {
    /** The receipt's rows, top to bottom, each read left to right ("TOTAL 450.00"). */
    data class Read(val rows: List<String>) : ReceiptText

    /** The photo has no text the reader could make out. */
    data object NoText : ReceiptText

    /** This phone can't run the reader (a 32-bit phone: the app ships it for 64-bit only). */
    data object Unavailable : ReceiptText

    /** The photo couldn't be opened or read. */
    data object Failed : ReceiptText
}

/**
 * [ReceiptTextReader] on ML Kit's bundled Latin-script text recognizer. The photo is opened and
 * decoded on [io], never the main thread (StrictMode caught 200 ms of disk reads there on the
 * Fold4). Nothing is logged.
 */
internal class MlKitReceiptTextReader(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ReceiptTextReader {

    override suspend fun read(image: Uri): ReceiptText = withContext(io) { readOnIo(image) }

    private suspend fun readOnIo(image: Uri): ReceiptText {
        if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) return ReceiptText.Unavailable
        return try {
            val text = recognize(InputImage.fromFilePath(context, image))
            val rows = text?.let { receiptRows(it.textBlocks.flatMap { block -> block.lines.mapNotNull(::box) }) }
            when {
                rows == null -> ReceiptText.Failed
                rows.isEmpty() -> ReceiptText.NoText
                else -> ReceiptText.Read(rows)
            }
        } catch (_: LinkageError) {
            ReceiptText.Unavailable
        } catch (_: java.io.IOException) {
            ReceiptText.Failed
        }
    }

    private suspend fun recognize(input: InputImage): Text? {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            suspendCancellableCoroutine { cont ->
                recognizer.process(input)
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resume(null) }
                    .addOnCanceledListener { cont.resume(null) }
            }
        } finally {
            recognizer.close()
        }
    }

    private fun box(line: Text.Line): TextBox? {
        val frame = line.boundingBox ?: return null
        return TextBox(line.text, left = frame.left, top = frame.top, bottom = frame.bottom)
    }
}

/** One recognized line of text and where it sits on the photo, in pixels. */
internal data class TextBox(val text: String, val left: Int, val top: Int, val bottom: Int) {
    val middle: Int get() = (top + bottom) / 2
}

/**
 * Recognized lines as the receipt's rows: lines whose vertical middles fall within the row's
 * height are one row, read left to right; rows go top to bottom. A receipt prints a label and
 * its amount far apart ("TOTAL" … "450.00"), and the reader often returns them as separate
 * lines: this puts them back together. Blank lines are dropped.
 */
internal fun receiptRows(lines: List<TextBox>): List<String> {
    val rows = mutableListOf<MutableList<TextBox>>()
    lines.filter { it.text.isNotBlank() }.sortedBy { it.middle }.forEach { line ->
        val row = rows.lastOrNull()
        val first = row?.first()
        if (first != null && line.middle in first.top..first.bottom) row.add(line) else rows.add(mutableListOf(line))
    }
    return rows.map { row -> row.sortedBy { it.left }.joinToString(" ") { it.text.trim() } }
}

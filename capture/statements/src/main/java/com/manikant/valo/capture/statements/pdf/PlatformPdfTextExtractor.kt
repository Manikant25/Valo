package com.manikant.valo.capture.statements.pdf

import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import com.manikant.valo.capture.statements.StatementProblem
import java.io.IOException

/**
 * Extracts PDF text with the platform's PDF renderer (PDFium inside Android), as decided in the
 * S1 decision log (#11): `PdfRenderer` with the password in `LoadParams`.
 *
 * - **Android 15+ (API 35):** `PdfRenderer(fd, LoadParams)` and `Page.getTextContents()`.
 * - **Android 11–14 with SDK extension S ≥ 13:** the same API back-ported as `PdfRendererPreV`,
 *   delivered by Google Play system updates.
 * - **Android 10 (API 29, the app's minSdk) and devices without the extension:**
 *   [StatementProblem.PdfNotSupported]; the import screen asks for the bank's CSV export instead.
 *   PdfBox-Android could fill this gap, but it is unmaintained (last release January 2023), adds
 *   megabytes to the APK and would parse untrusted files in-process; it stays the fallback in case
 *   platform text order proves poor on real statements.
 *
 * The file never touches disk: its bytes go into an anonymous in-memory file (`memfd`), which is
 * the seekable descriptor the renderer needs and is freed when the renderer closes.
 *
 * The password goes to the platform as a `String` (the only type `LoadParams` takes), so that copy
 * can't be wiped; it is never stored or logged and becomes garbage when this call returns.
 *
 * Licences: the renderer is part of the OS (PDFium, BSD-3-Clause), so the app bundles no PDF
 * library and needs no attribution entry for it. Tests write their fixtures with Apache PDFBox
 * (Apache-2.0), a test dependency only, not in the APK.
 */
internal class PlatformPdfTextExtractor : PdfTextExtractor {

    override val isSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM || hasBackPort()

    override fun extract(pdf: ByteArray, password: CharArray?): PdfText {
        val given = password?.takeIf { it.isNotEmpty() }
        return try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> PdfText.Pages(platform(pdf, given))

                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= BACK_PORT_EXTENSION ->
                    PdfText.Pages(backPort(pdf, given))

                else -> PdfText.Failed(StatementProblem.PdfNotSupported)
            }
        } catch (_: SecurityException) {
            // Thrown for a protected file opened without its password, or with a wrong one.
            PdfText.Failed(if (given == null) StatementProblem.NeedsPassword else StatementProblem.WrongPassword)
        } catch (_: IOException) {
            PdfText.Failed(StatementProblem.Unreadable)
        } catch (_: ErrnoException) {
            PdfText.Failed(StatementProblem.Unreadable)
        }
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun platform(pdf: ByteArray, password: CharArray?): List<String> {
        val params = LoadParams.Builder().apply { password?.let { setPassword(String(it)) } }.build()
        return opened(pdf) { fd -> PdfRenderer(fd, params) }.use { renderer ->
            (0 until renderer.pageCount).map { index ->
                renderer.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } }
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    @RequiresExtension(extension = Build.VERSION_CODES.S, version = BACK_PORT_EXTENSION)
    private fun backPort(pdf: ByteArray, password: CharArray?): List<String> {
        val params = LoadParams.Builder().apply { password?.let { setPassword(String(it)) } }.build()
        return opened(pdf) { fd -> PdfRendererPreV(fd, params) }.use { renderer ->
            (0 until renderer.pageCount).map { index ->
                renderer.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } }
            }
        }
    }

    private fun hasBackPort(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= BACK_PORT_EXTENSION

    /**
     * Opens a renderer on the bytes. The renderer owns the descriptor and closes it with itself; if
     * opening fails (wrong password, not a PDF), the descriptor is closed here.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private inline fun <T : AutoCloseable> opened(pdf: ByteArray, open: (ParcelFileDescriptor) -> T): T {
        val fd = inMemory(pdf)
        return runCatching { open(fd) }.onFailure { fd.close() }.getOrThrow()
    }

    /** The bytes as a seekable descriptor of an anonymous in-memory file. */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun inMemory(pdf: ByteArray): ParcelFileDescriptor {
        val fd = Os.memfd_create("statement", 0)
        try {
            var written = 0
            while (written < pdf.size) written += Os.write(fd, pdf, written, pdf.size - written)
            Os.lseek(fd, 0L, OsConstants.SEEK_SET)
            return ParcelFileDescriptor.dup(fd)
        } finally {
            Os.close(fd)
        }
    }

    private companion object {
        /** The S extension version that added `PdfRendererPreV`, `LoadParams` and page text. */
        const val BACK_PORT_EXTENSION = 13
    }
}

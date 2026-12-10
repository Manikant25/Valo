package com.manikant.valo.capture.statements.fixtures

import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.capture.statements.pdf.PdfText
import com.manikant.valo.capture.statements.pdf.PdfTextExtractor
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.apache.pdfbox.text.PDFTextStripper
import java.io.IOException

/**
 * The JVM stand-in for the platform renderer, with the same contract. [sortByPosition] `false`
 * keeps the drawing order, as PDFium does; `true` sorts each page's text top to bottom.
 */
internal class PdfBoxTextExtractor(private val sortByPosition: Boolean) : PdfTextExtractor {

    override val isSupported: Boolean = true

    override fun extract(pdf: ByteArray, password: CharArray?): PdfText {
        val given = password?.takeIf { it.isNotEmpty() }
        return try {
            Loader.loadPDF(pdf, given?.let(::String).orEmpty()).use { document ->
                PdfText.Pages(
                    (1..document.numberOfPages).map { page ->
                        PDFTextStripper().apply {
                            sortByPosition = this@PdfBoxTextExtractor.sortByPosition
                            startPage = page
                            endPage = page
                        }.getText(document)
                    },
                )
            }
        } catch (_: InvalidPasswordException) {
            PdfText.Failed(if (given == null) StatementProblem.NeedsPassword else StatementProblem.WrongPassword)
        } catch (_: IOException) {
            PdfText.Failed(StatementProblem.Unreadable)
        }
    }
}

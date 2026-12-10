package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.StatementProblem

/** A PDF's text, one string per page with lines in reading order, or why there is none. */
internal sealed interface PdfText {
    class Pages(val pages: List<String>) : PdfText

    /** `NeedsPassword`, `WrongPassword`, `Unreadable` or `PdfNotSupported`. */
    class Failed(val problem: StatementProblem) : PdfText
}

/** Gets the text out of a (possibly password-protected) PDF. */
internal interface PdfTextExtractor {

    /** Whether this device can extract text; otherwise every call fails with [StatementProblem.PdfNotSupported]. */
    val isSupported: Boolean

    /**
     * Extracts every page's text. [password] is read during the call and never kept or logged;
     * the caller owns the array and clears it. An empty password counts as none.
     */
    fun extract(pdf: ByteArray, password: CharArray?): PdfText
}

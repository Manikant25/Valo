package com.manikant.valo.capture.statements.pdf

/** One line of extracted PDF text, spaces collapsed. [page] counts from 0. */
internal class TextLine(val page: Int, val text: String)

/** Splits extracted page text into lines and recognises page furniture. */
internal object PdfTextLines {

    fun lines(pages: List<String>): List<TextLine> = pages.flatMapIndexed { page, text ->
        text.split(LINE_BREAK).map(::clean).filter { it.isNotEmpty() }.map { TextLine(page, it) }
    }

    /** Runs of spaces, tabs and the no-break spaces PDFs use become one space. */
    fun clean(text: String): String = text.replace(SPACES, " ").trim()

    /**
     * Page furniture that must not be read as a wrapped narration: page numbers, disclaimers,
     * links, and lines that every page repeats near its top or bottom (bank name, address).
     */
    fun furniture(lines: List<TextLine>): (TextLine) -> Boolean {
        val pages = lines.groupBy { it.page }.values
        val repeated = if (pages.size < 2) {
            emptySet()
        } else {
            val edges = pages.map { page -> edges(page).map(::shape).toSet() }
            // A frequent merchant's wrapped handle can end every page by chance; furniture never
            // shows up mid-page.
            val middles = pages.flatMap { page -> page - edges(page).toSet() }.map(::shape).toSet()
            edges.reduce { common, page -> common intersect page } - middles
        }
        return { line -> FURNITURE.any { it.containsMatchIn(line.text) } || shape(line) in repeated }
    }

    private fun edges(page: List<TextLine>): List<TextLine> =
        page.take(PAGE_TOP_LINES) + page.takeLast(PAGE_BOTTOM_LINES)

    /** Digits don't count: `Page 1 of 3` and `Page 2 of 3` are the same line. */
    private fun shape(line: TextLine): String = line.text.lowercase().replace(DIGITS, "#")

    private const val PAGE_TOP_LINES = 6
    private const val PAGE_BOTTOM_LINES = 3
    private val LINE_BREAK = Regex("\r\n|\r|\n")
    private val SPACES = Regex("""[\s\u00A0\u2007\u202F]+""")
    private val DIGITS = Regex("\\d+")
    private val FURNITURE = listOf(
        Regex("""\bpage\s*\d+""", RegexOption.IGNORE_CASE),
        Regex("""\b(computer|system)[- ]generated\b""", RegexOption.IGNORE_CASE),
        Regex("""\bsignature\b""", RegexOption.IGNORE_CASE),
        Regex("""\bend of (the )?statement\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(continued|contd)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bwww\.|https?://""", RegexOption.IGNORE_CASE),
        Regex(
            """\b(customer care|helpline|toll[- ]free|call us|registered office|regd\.? office)\b""",
            RegexOption.IGNORE_CASE,
        ),
    )
}

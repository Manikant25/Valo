package com.manikant.valo.ai.assistant

/**
 * Tidies the end of a half-written answer so it draws without flicker ([AnswerMarkdown.streamable]):
 * a line that is only a marker waits for its words, a table waits for its delimiter row and then
 * grows one complete row at a time, and an unclosed backtick, `**` or `*` is closed (or dropped
 * when nothing follows it yet).
 */
internal object MarkdownStreaming {

    fun streamable(text: String): String {
        val ended = text.endsWith('\n')
        val lines = text.split('\n').toMutableList()
        if (ended) lines.removeAt(lines.lastIndex)
        // A line that is only a marker so far ("-", "1.", "##", ">", "---") waits for its words.
        if (!ended && lines.isNotEmpty() && MARKER_ONLY.matches(lines.last())) lines.removeAt(lines.lastIndex)
        trimTable(lines, ended)
        return closeInline(lines.joinToString("\n"))
    }

    /** A table at the end shows from its delimiter row on, and then one complete row at a time. */
    private fun trimTable(lines: MutableList<String>, ended: Boolean) {
        val start = lines.indexOfLast { !isTableLine(it) } + 1
        if (start > lines.lastIndex) return
        val run = lines.size - start
        val delimiterDone = run >= 2 && DELIMITER_ROW.matches(lines[start + 1]) && (ended || run > 2)
        when {
            !delimiterDone -> repeat(run) { lines.removeAt(lines.lastIndex) }
            !ended && run > 2 && !rowComplete(lines.last(), lines[start]) -> lines.removeAt(lines.lastIndex)
        }
    }

    private fun isTableLine(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.startsWith('|') || (trimmed.endsWith('|') && trimmed.length > 1)
    }

    /** An unfinished row is shown once it ends with a pipe and has all the header's cells. */
    private fun rowComplete(row: String, header: String): Boolean =
        row.trimEnd().endsWith('|') && row.count { it == '|' } >= header.count { it == '|' }

    /** Closes an unclosed backtick, `**` or `*` in the last paragraph. */
    private fun closeInline(text: String): String {
        val paragraphStart = text.lastIndexOf("\n\n").let { if (it < 0) 0 else it + 2 }
        val head = text.substring(0, paragraphStart)
        var tail = text.substring(paragraphStart).trimEnd()
        if (tail.isEmpty()) return head.trimEnd()
        val outsideCode = tail.replace(CODE_SPAN, "")
        tail = closeCode(tail)
        tail = closeStrong(tail, outsideCode)
        tail = closeEmphasis(tail, outsideCode)
        return if (tail.isEmpty()) head.trimEnd() else head + tail
    }

    private fun closeCode(tail: String): String = when {
        tail.count { it == '`' } % 2 == 0 -> tail
        tail.endsWith('`') -> tail.dropLast(1).trimEnd()
        else -> "$tail`"
    }

    private fun closeStrong(tail: String, outsideCode: String): String = when {
        STRONG.findAll(outsideCode).count() % 2 == 0 -> tail
        tail.endsWith("**") -> tail.dropLast(2).trimEnd()
        else -> "$tail**"
    }

    /** A single `*`, not counting `**` or a bullet's star. */
    private fun closeEmphasis(tail: String, outsideCode: String): String {
        val singles = outsideCode.lines()
            .joinToString("\n") { it.replaceFirst(BULLET_STAR, "") }
            .replace(STRONG, "")
            .count { it == '*' }
        return when {
            singles % 2 == 0 -> tail
            tail.endsWith('*') && !tail.endsWith("**") -> tail.dropLast(1).trimEnd()
            else -> "$tail*"
        }
    }

    private val MARKER_ONLY = Regex("""^\s*(?:[-*+]|\d{1,9}[.)]|#{1,6}|>|[-=*_]{2,})?\s*$""")
    private val DELIMITER_ROW = Regex("""^\s*\|?\s*:?-+:?\s*(?:\|\s*:?-+:?\s*)*\|?\s*$""")
    private val CODE_SPAN = Regex("""`[^`]*`""")
    private val STRONG = Regex("""\*\*""")
    private val BULLET_STAR = Regex("""^\s*\*\s""")
}

package com.manikant.valo.ai.assistant

/** A run of answer text in one inline style. A `\n` inside it is a line break. */
data class MarkdownSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
)

/** The inline content of a paragraph, heading or table cell. */
data class MarkdownInline(val spans: List<MarkdownSpan>) {
    /** The words without any formatting. */
    val plain: String get() = spans.joinToString("") { it.text }

    companion object {
        fun plain(text: String) = MarkdownInline(listOf(MarkdownSpan(text)))
    }
}

/** What a chat answer can be made of (#274); anything else in the Markdown becomes one of these. */
sealed interface MarkdownBlock {
    data class Paragraph(val text: MarkdownInline) : MarkdownBlock

    /** A small heading; [level] 1–6 as written, drawn in two sizes. */
    data class Heading(val level: Int, val text: MarkdownInline) : MarkdownBlock

    /** A bullet or numbered list. An item holds paragraphs and at most one nested list. */
    data class ListBlock(val ordered: Boolean, val start: Int, val items: List<Item>) : MarkdownBlock {
        data class Item(val blocks: List<MarkdownBlock>)
    }

    data class Quote(val blocks: List<MarkdownBlock>) : MarkdownBlock

    /**
     * A GFM pipe table. Every row has as many cells as [header]. A [numeric] column holds amounts
     * (right-aligned in the table, or every filled cell a number) and is drawn right-aligned,
     * with tabular figures, never wrapped.
     */
    data class Table(
        val header: List<MarkdownInline>,
        val rows: List<List<MarkdownInline>>,
        val numeric: List<Boolean>,
    ) : MarkdownBlock
}

/**
 * Chat answers as Markdown (#274): parsed with commonmark-java (CommonMark + GFM tables) into
 * [MarkdownBlock]s, which the chat draws with its own components, and read back as plain text for
 * the grounding check, TalkBack and copying.
 *
 * Only what an answer needs survives: links keep their text and lose the URL, images keep their
 * alt text, code blocks and HTML become plain text, rules vanish, lists nest one level. Nothing
 * ever shows as raw syntax.
 *
 * While an answer streams ([parse] with `streaming`), the half-written end is tidied first
 * ([streamable]): an unclosed `**`, `*` or backtick is closed, a line that is only a list marker,
 * `#` or `>` waits for its words, and a table waits for its delimiter row and then grows row by
 * row, so nothing flickers from raw symbols to formatting.
 */
object AnswerMarkdown {

    /** [text]'s blocks; with [streaming], its half-written end is tidied first. */
    fun parse(text: String, streaming: Boolean = false): List<MarkdownBlock> {
        val source = if (streaming) MarkdownStreaming.streamable(text) else text
        if (source.isBlank()) return emptyList()
        val blocks = runCatching { MarkdownConverter(source).blocks() }.getOrNull()
        return when {
            blocks == null -> listOf(MarkdownBlock.Paragraph(MarkdownInline.plain(source.trim())))

            // Only a rule or an empty table, say: show the words rather than nothing.
            blocks.isEmpty() && source.any(Char::isLetterOrDigit) ->
                listOf(MarkdownBlock.Paragraph(MarkdownInline.plain(source.trim())))

            else -> blocks
        }
    }

    /**
     * The answer's words without formatting: what the grounding check reads, and what copying
     * gives. With [markers], list items keep "•" and their numbers and table cells are split by
     * tabs; without, there are no list numbers to mistake for figures.
     */
    fun plainText(text: String, markers: Boolean = true): String = plainText(parse(text), markers)

    /**
     * [text] as far as it can be drawn without flicker while more is coming (see above). Only
     * the end changes; what is complete is left as written.
     */
    fun streamable(text: String): String = MarkdownStreaming.streamable(text)

    fun plainText(blocks: List<MarkdownBlock>, markers: Boolean = true): String =
        blocks.joinToString(if (markers) "\n\n" else "\n") { block -> plain(block, markers, indent = "") }

    private fun plain(block: MarkdownBlock, markers: Boolean, indent: String): String = when (block) {
        is MarkdownBlock.Paragraph -> indent + block.text.plain

        is MarkdownBlock.Heading -> indent + block.text.plain

        is MarkdownBlock.Quote -> block.blocks.joinToString("\n") { plain(it, markers, indent) }

        is MarkdownBlock.Table -> (listOf(block.header) + block.rows).joinToString("\n") { row ->
            indent + row.joinToString(if (markers) "\t" else " ") { it.plain }
        }

        is MarkdownBlock.ListBlock -> block.items.withIndex().joinToString("\n") { (i, item) ->
            val marker = if (block.ordered) "${block.start + i}. " else "• "
            item.blocks.withIndex().joinToString("\n") { (j, inner) ->
                when {
                    inner is MarkdownBlock.ListBlock -> plain(inner, markers, "$indent  ")
                    j == 0 && markers -> indent + marker + plain(inner, markers, "").trimStart()
                    else -> plain(inner, markers, indent)
                }
            }
        }
    }
}

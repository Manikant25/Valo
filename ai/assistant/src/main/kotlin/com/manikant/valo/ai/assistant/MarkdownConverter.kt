package com.manikant.valo.ai.assistant

import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlInline
import org.commonmark.node.ListBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

/**
 * One answer's [source] parsed by commonmark-java (CommonMark + GFM tables) and turned into
 * [MarkdownBlock]s (see [AnswerMarkdown] for what survives).
 */
internal class MarkdownConverter(private val source: String) {

    fun blocks(): List<MarkdownBlock> = blocks(PARSER.parse(source), depth = 0)

    private fun blocks(parent: Node, depth: Int): List<MarkdownBlock> =
        MarkdownInlines.children(parent).flatMap { block(it, depth) }

    private fun block(node: Node, depth: Int): List<MarkdownBlock> = when (node) {
        is Paragraph -> listOfNotNull(
            MarkdownTables.pipeLines(sourceLines(node)) ?: paragraph(MarkdownInlines.of(node)),
        )

        is Heading -> listOfNotNull(heading(node))

        is BulletList -> list(node, ordered = false, start = 1, depth = depth)

        is OrderedList -> list(node, ordered = true, start = node.markerStartNumber ?: 1, depth = depth)

        is BlockQuote -> listOfNotNull(quote(node, depth))

        is TableBlock -> listOfNotNull(MarkdownTables.table(node))

        is FencedCodeBlock -> listOfNotNull(paragraph(MarkdownInline.plain(node.literal.trimEnd())))

        is ThematicBreak -> emptyList()

        // Anything else (an extension's block, say) shows as its words.
        else -> listOfNotNull(paragraph(MarkdownInline.plain(MarkdownInlines.textOf(node))))
    }

    private fun heading(node: Heading): MarkdownBlock? =
        MarkdownInlines.of(node).takeIf { it.plain.isNotBlank() }?.let { MarkdownBlock.Heading(node.level, it) }

    private fun quote(node: BlockQuote, depth: Int): MarkdownBlock? =
        blocks(node, depth).takeIf { it.isNotEmpty() }?.let { MarkdownBlock.Quote(it) }

    /** A paragraph's lines as the model wrote them. */
    private fun sourceLines(node: Paragraph): List<String> =
        node.sourceSpans.map { source.substring(it.inputIndex, it.inputIndex + it.length).trim() }

    private fun paragraph(text: MarkdownInline): MarkdownBlock? =
        text.takeIf { it.plain.isNotBlank() }?.let { MarkdownBlock.Paragraph(it) }

    /** A list; deeper than one nested level, its items carry on as lines of their parent item. */
    private fun list(node: ListBlock, ordered: Boolean, start: Int, depth: Int): List<MarkdownBlock> {
        val items = MarkdownInlines.children(node).filterIsInstance<ListItem>()
            .map { MarkdownBlock.ListBlock.Item(blocks(it, depth + 1)) }
        return when {
            items.isEmpty() -> emptyList()

            depth < MAX_LIST_DEPTH -> listOf(MarkdownBlock.ListBlock(ordered, start, items))

            else -> items.mapIndexed { i, item ->
                val marker = if (ordered) "${start + i}. " else "• "
                val words = AnswerMarkdown.plainText(item.blocks, markers = true).replace("\n\n", "\n")
                MarkdownBlock.Paragraph(MarkdownInline.plain(marker + words))
            }
        }
    }

    companion object {
        internal val PARSER: Parser = Parser.builder()
            .extensions(listOf(TablesExtension.create()))
            // An indented line is never code in an answer, and raw HTML is never drawn.
            .enabledBlockTypes(
                setOf(
                    Heading::class.java,
                    ThematicBreak::class.java,
                    FencedCodeBlock::class.java,
                    BlockQuote::class.java,
                    ListBlock::class.java,
                ),
            )
            // Block source spans, for a table written without its delimiter row ([pipeLines]).
            .includeSourceSpans(IncludeSourceSpans.BLOCKS)
            .build()

        /** One nested level: a top-level list's items may hold a list, and that's all. */
        private const val MAX_LIST_DEPTH = 2
    }
}

/** GFM tables, and a table written without its delimiter row. */
internal object MarkdownTables {

    fun table(node: TableBlock): MarkdownBlock.Table? {
        val rows = mutableListOf<List<TableCell>>()
        fun collect(n: Node) {
            MarkdownInlines.children(n).forEach { child ->
                if (child is TableRow) rows += cells(child) else collect(child)
            }
        }
        collect(node)
        val header = rows.firstOrNull()?.takeIf { cells -> cells.all { it.isHeader } } ?: return null
        val width = header.size
        val body = rows.drop(1).map { cells ->
            List(width) { i -> cells.getOrNull(i)?.let(MarkdownInlines::of) ?: EMPTY }
        }
        val numeric = numericColumns(width, body) { header[it].alignment == TableCell.Alignment.RIGHT }
        return MarkdownBlock.Table(header.map(MarkdownInlines::of), body, numeric)
    }

    private fun cells(row: TableRow) = MarkdownInlines.children(row).filterIsInstance<TableCell>()

    /** A column of amounts: right-aligned in the source, or every filled cell a number. */
    private fun numericColumns(width: Int, body: List<List<MarkdownInline>>, rightAligned: (Int) -> Boolean) =
        List(width) { column ->
            val filled = body.map { it[column].plain.trim() }.filter { it.isNotEmpty() }
            rightAligned(column) || (filled.isNotEmpty() && filled.all { NUMERIC_CELL.matches(it) })
        }

    /**
     * A table the model wrote without its delimiter row: two or more lines that all start and end
     * with a pipe. Drawn as a table, first line the header, rather than as pipes.
     */
    fun pipeLines(lines: List<String>): MarkdownBlock.Table? {
        if (lines.size < 2 || !lines.all(::isPipeLine)) return null
        val cells = lines.map { line -> line.removePrefix("|").removeSuffix("|").split('|').map { cell(it.trim()) } }
        val width = cells.first().size
        val body = cells.drop(1).map { row -> List(width) { i -> row.getOrNull(i) ?: EMPTY } }
        return MarkdownBlock.Table(cells.first(), body, numericColumns(width, body) { false })
    }

    private fun isPipeLine(line: String) = line.length > 1 && line.startsWith('|') && line.endsWith('|')

    private fun cell(text: String): MarkdownInline =
        (MarkdownConverter.PARSER.parse(text).firstChild as? Paragraph)?.let(MarkdownInlines::of) ?: EMPTY

    private val EMPTY = MarkdownInline(emptyList())

    /** An amount, count or percentage: a sign, a currency before or after, digits with separators. */
    private val NUMERIC_CELL = Regex("""^[-+−]?\s?(?:[^\d\s]{1,3}\s?)?[-+−]?\d[\d.,'’  ]*(?:\s?(?:%|[^\d\s]{1,3}))?$""")
}

/** Inline content: words with their bold, italic and code, nothing else. */
internal object MarkdownInlines {

    fun of(parent: Node): MarkdownInline {
        val spans = mutableListOf<MarkdownSpan>()
        children(parent).forEach { walk(it, MarkdownSpan(""), spans) }
        return MarkdownInline(spans.trimLineBreaks())
    }

    private fun walk(node: Node, style: MarkdownSpan, spans: MutableList<MarkdownSpan>) {
        val leaf = leafText(node)
        when {
            leaf != null -> spans.add(leaf, if (node is Code) style.copy(code = true) else style)

            node is HtmlInline -> Unit

            else -> {
                val inner = when (node) {
                    is Emphasis -> style.copy(italic = true)

                    is StrongEmphasis -> style.copy(bold = true)

                    // A link is its words, never a way out of the app; an image is its alt text.
                    else -> style
                }
                children(node).forEach { walk(it, inner, spans) }
            }
        }
    }

    /** The words of a node with no children: text, code or a line break. */
    private fun leafText(node: Node): String? = when (node) {
        // A `**` left in the words is an unmatched delimiter: never shown.
        is Text -> node.literal.replace("**", "")

        is Code -> node.literal

        is SoftLineBreak, is HardLineBreak -> "\n"

        else -> null
    }

    private fun MutableList<MarkdownSpan>.add(text: String, style: MarkdownSpan) {
        if (text.isEmpty()) return
        val last = lastOrNull()
        if (last != null && last.copy(text = "") == style.copy(text = "")) {
            this[lastIndex] = last.copy(text = last.text + text)
        } else {
            this += style.copy(text = text)
        }
    }

    /** No line break at the very start or end of a paragraph or cell. */
    private fun List<MarkdownSpan>.trimLineBreaks(): List<MarkdownSpan> {
        if (isEmpty()) return this
        val out = toMutableList()
        out[0] = out[0].copy(text = out[0].text.trimStart('\n'))
        out[out.lastIndex] = out.last().copy(text = out.last().text.trimEnd('\n', ' '))
        return out.filter { it.text.isNotEmpty() }
    }

    /** All the words under [node], line breaks kept. */
    fun textOf(node: Node): String = buildString {
        fun collect(n: Node) {
            val leaf = if (n is Text) n.literal else leafText(n)
            if (leaf != null) append(leaf) else children(n).forEach(::collect)
        }
        collect(node)
    }.trim()

    fun children(node: Node): List<Node> = generateSequence(node.firstChild) { it.next }.toList()
}

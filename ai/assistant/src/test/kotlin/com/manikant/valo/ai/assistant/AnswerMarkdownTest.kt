package com.manikant.valo.ai.assistant

import com.manikant.valo.ai.assistant.MarkdownBlock.Heading
import com.manikant.valo.ai.assistant.MarkdownBlock.ListBlock
import com.manikant.valo.ai.assistant.MarkdownBlock.Paragraph
import com.manikant.valo.ai.assistant.MarkdownBlock.Quote
import com.manikant.valo.ai.assistant.MarkdownBlock.Table
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic answers only: no real amounts, merchants or accounts.
class AnswerMarkdownTest {

    private fun parse(text: String, streaming: Boolean = false) = AnswerMarkdown.parse(text, streaming)

    private fun lines(vararg lines: String) = lines.joinToString("\n")

    private fun MarkdownBlock.plain(): String = AnswerMarkdown.plainText(listOf(this))

    /** Every character that shows, for checking that no syntax leaks through. */
    private fun shown(text: String, streaming: Boolean = false) = AnswerMarkdown.plainText(parse(text, streaming))

    @Test
    fun `a plain answer is one paragraph, line breaks kept`() {
        val blocks = parse("You spent ₹1,200 this month.\nThat's less than last month.")
        assertEquals(1, blocks.size)
        assertEquals("You spent ₹1,200 this month.\nThat's less than last month.", blocks[0].plain())
    }

    @Test
    fun `bold, italic and inline code are spans, not symbols`() {
        val paragraph = parse("You spent **₹4,024** on *food*, id `food_delivery`.").single() as Paragraph
        val spans = paragraph.text.spans
        assertEquals("You spent ₹4,024 on food, id food_delivery.", paragraph.text.plain)
        assertTrue(spans.single { it.text == "₹4,024" }.bold)
        assertTrue(spans.single { it.text == "food" }.italic)
        assertTrue(spans.single { it.text == "food_delivery" }.code)
    }

    @Test
    fun `snake_case words stay as written`() {
        assertEquals("cash_flow and food_delivery", shown("cash_flow and food_delivery"))
    }

    @Test
    fun `headings of any level are small headings`() {
        val blocks = parse("# Big\n### Smaller\nText")
        assertEquals(listOf(1, 3), blocks.filterIsInstance<Heading>().map { it.level })
        assertEquals("Big", (blocks[0] as Heading).text.plain)
    }

    @Test
    fun `bullet and numbered lists, with one nested level`() {
        val bullets = parse(lines("- Food", "- Rent", "  - Deposit", "- Fuel")).single() as ListBlock
        assertFalse(bullets.ordered)
        assertEquals(3, bullets.items.size)
        val nested = bullets.items[1].blocks.filterIsInstance<ListBlock>().single()
        assertEquals("Deposit", nested.items.single().blocks.single().plain())

        val numbered = parse("3. First\n4. Second").single() as ListBlock
        assertTrue(numbered.ordered)
        assertEquals(3, numbered.start)
        assertEquals("3. First\n4. Second", numbered.plain())
    }

    @Test
    fun `a list nested deeper than one level carries on as lines of its parent`() {
        val list = parse(lines("- A", "  - B", "    - C", "      - D")).single() as ListBlock
        val second = list.items.single().blocks.filterIsInstance<ListBlock>().single()
        val inner = second.items.single().blocks
        assertTrue(inner.none { it is ListBlock })
        assertEquals(listOf("B", "• C\n• D"), inner.map { it.plain() })
    }

    @Test
    fun `block quotes keep their words`() {
        val quote = parse("> Note: one payment is **pending**.").single() as Quote
        assertEquals("Note: one payment is pending.", quote.blocks.single().plain())
    }

    @Test
    fun `a pipe table has a header, rows of equal width and numeric columns`() {
        val table = parse(
            """
            | Month | Spent | Change |
            |---|---:|---|
            | Nov | ₹12,400 | +8% |
            | Dec | **₹13,392** |
            """.trimIndent(),
        ).single() as Table
        assertEquals(listOf("Month", "Spent", "Change"), table.header.map { it.plain })
        assertEquals(listOf("Dec", "₹13,392", ""), table.rows[1].map { it.plain })
        // Spent is right-aligned in the source; Change holds only numbers; Month is words.
        assertEquals(listOf(false, true, true), table.numeric)
    }

    @Test
    fun `numeric columns are found from amounts in any currency and format`() {
        val table = parse(
            lines("| Item | Amount |", "|---|---|", "| A | $1,234.50 |", "| B | 1.234,50 € |", "| C | -₹99 |"),
        ).single() as Table
        assertEquals(listOf(false, true), table.numeric)
    }

    @Test
    fun `links are their words, images their alt text, never a URL`() {
        val text = shown(
            "See [your bills](https://example.com/bills) and ![chart](https://example.com/c.png) <b>now</b>.",
        )
        assertEquals("See your bills and chart now.", text)
        assertFalse(text.contains("http"))
    }

    @Test
    fun `code blocks, indented lines and HTML become plain words`() {
        assertEquals("total = 5", shown("```\ntotal = 5\n```"))
        assertEquals("indented line", shown("    indented line"))
        // Tags are dropped, their words kept.
        assertEquals("hi", shown("<div>hi</div>"))
    }

    @Test
    fun `a rule vanishes, but a rule alone still shows its words`() {
        assertEquals(lines("Above", "", "Below"), shown(lines("Above", "", "---", "", "Below")))
        assertTrue(parse("***").isEmpty())
    }

    @Test
    fun `broken syntax shows as words without stray markers`() {
        assertEquals("unclosed bold", shown("**unclosed bold"))
        assertEquals("| just | a pipe line", shown("| just | a pipe line"))
        assertEquals("5 * 2", shown("5 * 2"))
        assertTrue(parse("   \n\n ").isEmpty())
    }

    @Test
    fun `a table without its delimiter row is still a table, not pipes`() {
        val table = parse("| Month | Spent |\n| Nov | **₹12,400** |\n| Dec | ₹13,392 |").single() as Table
        assertEquals(listOf("Month", "Spent"), table.header.map { it.plain })
        assertEquals(listOf("Nov", "₹12,400"), table.rows[0].map { it.plain })
        assertTrue(table.rows[0][1].spans.single().bold)
        assertEquals(listOf(false, true), table.numeric)
    }

    @Test
    fun `plain text for copying keeps list markers and splits cells by tabs, for grounding it has neither`() {
        val answer = lines(
            "Top costs:",
            "",
            "1. **Rent** ₹9,000",
            "2. Food ₹2,100",
            "",
            "| Month | Spent |",
            "|---|---|",
            "| Nov | ₹12,400 |",
        )
        assertEquals(
            lines("Top costs:", "", "1. Rent ₹9,000", "2. Food ₹2,100", "", "Month\tSpent", "Nov\t₹12,400"),
            AnswerMarkdown.plainText(answer),
        )
        assertEquals(
            lines("Top costs:", "Rent ₹9,000", "Food ₹2,100", "Month Spent", "Nov ₹12,400"),
            AnswerMarkdown.plainText(answer, markers = false),
        )
    }

    // ---- Streaming -----------------------------------------------------------------------------

    @Test
    fun `an unclosed bold or italic is closed while streaming, so it never shows as stars`() {
        val bold = parse("You spent **₹4,0", streaming = true).single() as Paragraph
        assertEquals("You spent ₹4,0", bold.text.plain)
        assertTrue(bold.text.spans.last().bold)

        val italic = parse("This is *roughly", streaming = true).single() as Paragraph
        assertTrue(italic.text.spans.last().italic)

        assertEquals("You spent", shown("You spent **", streaming = true))
        assertEquals("You spent", shown("You spent *", streaming = true))
        assertEquals("id food", shown("id `food", streaming = true))
    }

    @Test
    fun `a closed delimiter and a bullet star are left alone while streaming`() {
        assertEquals("Spent ₹4,024 today", shown("Spent **₹4,024** today", streaming = true))
        val list = parse("* Food\n* Rent", streaming = true).single() as ListBlock
        assertEquals(2, list.items.size)
    }

    @Test
    fun `a line that is only a marker waits for its words`() {
        listOf("-", "1.", "##", ">", "---", "*").forEach { marker ->
            val blocks = parse("Your costs\n$marker", streaming = true)
            assertEquals(marker, listOf(Paragraph(MarkdownInline.plain("Your costs"))), blocks)
        }
        // Finished, a "-" under a paragraph is what CommonMark says it is: not hidden.
        assertTrue(parse("Your costs\n-", streaming = false).isNotEmpty())
    }

    @Test
    fun `a table waits for its delimiter row, then grows row by row`() {
        val header = "Here you go:\n\n| Month | Spent |"
        assertEquals("Here you go:", shown(header, streaming = true))
        assertEquals("Here you go:", shown("$header\n|---|-", streaming = true))
        val headerOnly = parse("$header\n|---|---:|\n", streaming = true)
        assertEquals(0, (headerOnly.last() as Table).rows.size)

        val halfRow = parse("$header\n|---|---:|\n| Nov | ₹12,4", streaming = true)
        assertEquals(0, (halfRow.last() as Table).rows.size)

        val fullRow = parse("$header\n|---|---:|\n| Nov | ₹12,400 |", streaming = true)
        assertEquals(listOf("Nov", "₹12,400"), (fullRow.last() as Table).rows.single().map { it.plain })

        val nextRow = parse(lines(header, "|---|---:|", "| Nov | ₹12,400 |", "| Dec"), streaming = true)
        assertEquals(1, (nextRow.last() as Table).rows.size)
    }

    @Test
    fun `every prefix of a formatted answer streams without raw syntax`() {
        val answer = """
            You spent **₹13,392** in December, *a little* more than November.

            - **Rent** stayed at ₹9,000
            - Food rose to ₹2,100
              - mostly `food_delivery`

            | Month | Spent |
            |---|---:|
            | Nov | ₹12,400 |
            | Dec | ₹13,392 |

            > One payment is still pending.
        """.trimIndent()
        for (end in 1..answer.length) {
            val text = shown(answer.substring(0, end), streaming = true)
            val syntax = text.contains("**") || text.contains('|') || text.contains('`')
            assertFalse("prefix $end shows syntax: $text", syntax)
            val marker = text.lines().any { it.startsWith("#") || it.startsWith(">") }
            assertFalse("prefix $end shows a heading or quote marker: $text", marker)
        }
    }

    @Test
    fun `streaming text that is complete parses as the finished answer does`() {
        val answer = lines("You spent **₹1,200**.", "", "| A | B |", "|---|---|", "| x | 1 |", "")
        assertEquals(parse(answer), parse(answer, streaming = true))
    }
}

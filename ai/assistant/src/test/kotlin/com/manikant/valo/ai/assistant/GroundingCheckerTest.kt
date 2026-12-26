package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundingCheckerTest {

    private val result = """{"period":"1 Dec – 19 Dec","total":"₹1,23,456","transaction_count":42,"coverage_pct":92}"""

    private fun check(answer: String, vararg sources: String) = GroundingChecker.check(answer, sources.toList())

    @Test
    fun `numbers copied from a result pass, whatever the grouping`() {
        assertTrue(check("You spent ₹1,23,456 from 1 Dec to 19 Dec, in 42 payments (92% covered).", result).grounded)
        assertTrue(check("That's 123,456 rupees.", result).grounded)
        assertTrue(check("Total: 123456", result).grounded)
    }

    @Test
    fun `locale formats match by value`() {
        assertTrue(check("Du hast 1.234,56 € ausgegeben.", """"total":"€1,234.56"""").grounded)
        assertTrue(check("Vous avez dépensé 1\u202F234,56 €.", "total: 1,234.56 EUR").grounded)
        assertTrue(check("R$ 1.234,56", "1234.56").grounded)
    }

    @Test
    fun `formatted answers are checked on their words, table cells included (#274)`() {
        val source = """{"total":"₹4,024","rows":[{"name":"rent","amount":"₹9,000"},""" +
            """{"name":"food","amount":"₹2,100"}]}"""
        assertTrue(check("You spent **₹4,024** this month.", source).grounded)
        assertTrue(check("*About* `₹4,024` in all.", source).grounded)
        val table = listOf(
            "| Category | Spent |",
            "|---|---:|",
            "| Rent | **₹9,000** |",
            "| Food | ₹2,100 |",
        ).joinToString("\n")
        assertTrue(check(table, source).grounded)
        // A cell with a figure from nowhere is still caught, as written.
        assertEquals(listOf("₹2,500".drop(1)), check(table.replace("₹2,100", "₹2,500"), source).ungrounded)
    }

    @Test
    fun `a numbered list's markers are not figures, but its figures are checked`() {
        val source = """{"a":"₹10","b":"₹20","c":"₹30","d":"₹40","e":"₹50"}"""
        val list = (1..5).joinToString("\n") { "$it. Item ₹${it * 10}" }
        assertTrue(check(list, source).grounded)
        assertEquals(listOf("60"), check("$list\n6. Item ₹60", source).ungrounded)
    }

    @Test
    fun `a number from nowhere is named as written`() {
        assertEquals(listOf("1,30,000", "45"), check("About ₹1,30,000 over 45 payments.", result).ungrounded)
        assertEquals(listOf("3,000"), check("Roughly ₹3,000.", "3").ungrounded)
    }

    @Test
    fun `numbers only in earlier turns are not sources, this turn's are`() {
        val context = TurnContext(
            LocalDate(2026, 12, 19),
            notes = listOf("₹8,000 to Ramesh is rent"),
            history = listOf(ChatTurn("How much on fuel in 2025?", "₹41,250 on fuel, 37 fill-ups.")),
        )
        val run = ToolOutcome.Done(ToolCall("get_total_spend"), buildJsonObject { put("total", "₹2,500") })
        val sources = GroundingChecker.sources("And this month?", context, listOf(run))

        assertEquals(
            listOf("41,250", "37", "2025"),
            GroundingChecker.check("₹2,500, down from ₹41,250 over 37 fill-ups in 2025.", sources).ungrounded,
        )
        assertTrue(GroundingChecker.check("₹2,500 this month; rent is ₹8,000.", sources).grounded)
    }

    @Test
    fun `small constants need no source`() {
        assertTrue(check("Your top 3 categories make up 100% of it.").grounded)
    }
}

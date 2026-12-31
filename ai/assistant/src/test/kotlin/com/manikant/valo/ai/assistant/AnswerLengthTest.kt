package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic results only.
class AnswerLengthTest {

    private fun done(tool: String, json: String = "{}") =
        ToolOutcome.Done(ToolCall(tool), Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `one figure gets a sentence, a breakdown its main points, an explanation a paragraph`() {
        assertEquals(AnswerLength.FIGURE, AnswerLength.of("How much did I spend?", done("get_total_spend")))
        assertEquals(AnswerLength.FIGURE, AnswerLength.of("How much can I spend today?", done("get_safe_to_spend")))
        assertEquals(AnswerLength.COMPARE, AnswerLength.of("This month vs last?", done("compare_periods")))
        assertEquals(AnswerLength.POINTS, AnswerLength.of("Show my payments", done("list_transactions")))
        assertEquals(AnswerLength.EXPLAIN, AnswerLength.of("Can I buy a phone?", done("check_affordability")))
        assertEquals(AnswerLength.EXPLAIN, AnswerLength.of("Where did my money go?", done("explain_balance_change")))
    }

    @Test
    fun `the question can ask for more than its tool gives, never less`() {
        assertEquals(AnswerLength.EXPLAIN, AnswerLength.of("Why did I spend so much?", done("get_total_spend")))
        assertEquals(AnswerLength.EXPLAIN, AnswerLength.of("itna kharcha kyun hua?", done("get_total_spend")))
        assertEquals(AnswerLength.POINTS, AnswerLength.of("Which category was biggest?", done("get_total_spend")))
        assertEquals(AnswerLength.EXPLAIN, AnswerLength.of("How much?", done("simulate_cut")))
    }

    @Test
    fun `a result split into groups gets its main points, however the question put it (#359)`() {
        val grouped = done("get_total_spend", """{"total":"₹900","by_category":[{"name":"rent","amount":"₹600"}]}""")
        assertEquals(AnswerLength.POINTS, AnswerLength.of("break it down by category", grouped))
        val empty = done("get_total_spend", """{"total":"₹0","by_category":[]}""")
        assertEquals(AnswerLength.FIGURE, AnswerLength.of("break it down by category", empty))
        assertEquals(AnswerLength.FIGURE, AnswerLength.of("how much in 90 days", done("get_total_spend")))
    }

    @Test
    fun `a breakdown's answer is told not to say a total of beside its figure (#359)`() {
        assertTrue(
            AnswerLength.POINTS.line(2, grouped = true)
                .startsWith(
                    """Length: two or three sentences or a short list on what stands out, the key figure in """ +
                        """**bold** (never "a total of");""",
                ),
        )
        assertFalse(AnswerLength.POINTS.line(2).contains("""(never "a total of")"""))
    }

    @Test
    fun `an unavailable result is said as it is`() {
        val noPayday = done("check_affordability", """{"unavailable":"no_payday","message":"No payday yet."}""")
        assertEquals(AnswerLength.FIGURE, AnswerLength.of("Can I afford a phone?", noPayday))
    }

    @Test
    fun `a tool the guide doesn't know gets its main points`() {
        assertEquals(AnswerLength.POINTS, AnswerLength.of("Anything?", done("some_new_tool")))
    }

    @Test
    fun `a long result leaves its rows to the card`() {
        val rows = """{"total":"₹900","by_category":[{"n":1},{"n":2},{"n":3},{"n":4},{"n":5}]}"""
        val result = Json.parseToJsonElement(rows) as JsonObject
        assertEquals(5, AnswerLength.rows(result))
        assertTrue(AnswerLength.POINTS.line(AnswerLength.rows(result)).contains("The card lists all the rows"))
        assertFalse(AnswerLength.FIGURE.line(2).contains("lists all the rows"))
        assertTrue(AnswerLength.FIGURE.line(0).startsWith("Length: one short, warm sentence"))
    }
}

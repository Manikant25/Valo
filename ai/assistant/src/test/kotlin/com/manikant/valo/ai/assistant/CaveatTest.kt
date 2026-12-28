package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.QueryDirection
import com.manikant.valo.domain.tools.QueryGroup
import com.manikant.valo.domain.tools.QueryMetric
import com.manikant.valo.domain.tools.QueryPer
import com.manikant.valo.domain.tools.QuestionIntent
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic results only.
class CaveatTest {

    private fun done(tool: String, json: String = """{"total":"₹4,120"}""") =
        ToolOutcome.Done(ToolCall(tool), Json.parseToJsonElement(json).jsonObject)

    @Test
    fun `a plain figure question gets no caveat`() {
        assertNull(Caveat.missing(QuestionIntent.NONE, done("get_total_spend")))
        assertNull(Caveat.missing(QuestionIntent(howMuch = true), done("get_total_spend")))
        assertNull(Caveat.missing(QuestionIntent(metric = QueryMetric.SUM), done("get_total_spend")))
    }

    @Test
    fun `what the question asked and the result lacks is named`() {
        val weekly = QuestionIntent(metric = QueryMetric.AVG, per = QueryPer.WEEK)
        assertEquals("an average per week", Caveat.missing(weekly, done("get_total_spend")))
        val median = QuestionIntent(metric = QueryMetric.MEDIAN)
        assertEquals("the median", Caveat.missing(median, done("get_total_spend")))
        val savings = QuestionIntent(direction = QueryDirection.BOTH)
        assertEquals("your savings", Caveat.missing(savings, done("get_total_spend")))
        val byCategory = QuestionIntent(groupBy = QueryGroup.CATEGORY)
        assertEquals("a split by category", Caveat.missing(byCategory, done("get_total_spend")))
    }

    @Test
    fun `a part left out, another currency or the money held now are named when the result lacks them`() {
        val food = done("get_total_spend")
        assertEquals(
            "the total with that part left out",
            Caveat.missing(QuestionIntent.NONE, food, "food but not the mess"),
        )
        assertEquals("the amount in euros", Caveat.missing(QuestionIntent.NONE, food, "how much of that in euros?"))
        val euros = done("get_total_spend", """{"total":"€1,240"}""")
        assertNull(Caveat.missing(QuestionIntent.NONE, euros, "how much of that in euros?"))
        val perDay = done("get_safe_to_spend", """{"per_day":"₹900","payday":"31 Dec","held":"₹2,000"}""")
        assertEquals(
            "how much your accounts hold right now",
            Caveat.missing(QuestionIntent.NONE, perDay, "how much money do i have right now"),
        )
    }

    @Test
    fun `nothing is missing when the result has it`() {
        val weekly = QuestionIntent(metric = QueryMetric.AVG, per = QueryPer.WEEK)
        assertNull(Caveat.missing(weekly, done("query_money", """{"metric":"average per week","value":"₹900"}""")))
        val byCategory = QuestionIntent(groupBy = QueryGroup.CATEGORY)
        val rows = """{"total":"₹900","by_category":[{"name":"food","amount":"₹600"},""" +
            """{"name":"fuel","amount":"₹300"}]}"""
        assertNull(Caveat.missing(byCategory, done("get_total_spend", rows)))
        val saved = """{"money_in":"₹9,000","spent":"₹6,000","net":"₹3,000"}"""
        assertNull(Caveat.missing(QuestionIntent(direction = QueryDirection.BOTH), done("get_total_spend", saved)))
    }

    @Test
    fun `the result message allows a caveat only when something is missing, in natural words`() {
        val builder = PromptBuilder()
        val plain = builder.toolResult(done("get_total_spend"), 2, "How much did I spend in March?")
        assertFalse(plain.contains("can't work out"))
        assertTrue(plain.contains("nothing about what you can't tell"))
        assertTrue(plain.contains("""never "a total of", "this result" or "cannot""""))
        val weekly = QuestionIntent(metric = QueryMetric.AVG, per = QueryPer.WEEK)
        val asked = builder.toolResult(done("get_total_spend"), 2, "Average weekly spend?", weekly)
        assertTrue(asked.contains(""""I can't work out an average per week yet.""""))
    }
}

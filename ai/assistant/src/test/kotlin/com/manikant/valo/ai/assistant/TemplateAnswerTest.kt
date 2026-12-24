package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Test

class TemplateAnswerTest {

    @Test
    fun `a breakdown by category is written with the categories' names (#171)`() {
        val spend = buildJsonObject {
            put("view", "spent")
            put("total", "₹4,600")
            putJsonArray("by_category") {
                addJsonObject {
                    put("name", "bills_utilities")
                    put("amount", "₹3,400")
                }
                addJsonObject {
                    put("name", "2 others")
                    put("amount", "₹1,200")
                }
            }
        }
        val answer = TemplateAnswer.of(listOf(ToolOutcome.Done(ToolCall("get_total_spend"), spend)))
        val expected =
            listOf("Here's what I found:", "• Total: ₹4,600", "• Bills and utilities: ₹3,400", "• 2 others: ₹1,200")
        assertEquals(expected.joinToString("\n"), answer)
    }
}

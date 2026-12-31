package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.core.data.assistant.RestReason
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.domain.tools.InvalidCall
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatModelsTest {

    private fun done(tool: String, result: String) =
        ToolOutcome.Done(ToolCall(tool), Json.parseToJsonElement(result).jsonObject)

    @Test
    fun `the basis is the largest count and the lowest coverage the tools gave`() {
        val basis = AnswerBasis.of(
            listOf(
                done("get_total_spend", """{"transaction_count": 12, "coverage_pct": 92}"""),
                done("list_transactions", """{"matching": 30, "shown": 10}"""),
                done("get_total_spend", """{"transaction_count": 3, "coverage_pct": 80}"""),
            ),
        )
        assertEquals(AnswerBasis(transactions = 30, coveragePercent = 80), basis)
        assertTrue(AnswerBasis.of(listOf(done("get_owed", """{"total_owed": "₹0"}"""))).isEmpty)
    }

    @Test
    fun `a step names its period, grouping and filters`() {
        val step = ToolStep.of(AssistantPreviewData.spendRun)
        assertEquals("get_total_spend", step.tool)
        assertEquals("1 Dec – 19 Dec", step.period)
        assertEquals("category", step.groupBy)
        assertFalse(step.rejected)

        val filtered = ToolStep.of(
            ToolOutcome.Done(
                ToolCall(
                    "compare_periods",
                    Json.parseToJsonElement("""{"filter": {"categories": ["groceries", "dining_out"]}}""").jsonObject,
                ),
                Json.parseToJsonElement("""{"period_a": "1 Dec – 19 Dec", "period_b": "1 Nov – 30 Nov"}""").jsonObject,
            ),
        )
        assertEquals("1 Dec – 19 Dec / 1 Nov – 30 Nov", filtered.period)
        assertEquals(listOf("groceries", "dining_out"), filtered.filter)
    }

    @Test
    fun `a rejected or unavailable step says so`() {
        assertTrue(
            ToolStep.of(ToolOutcome.Rejected(ToolCall("get_owed"), InvalidCall("get_owed", emptyList()))).rejected,
        )
        val noPayday =
            done(
                "get_safe_to_spend",
                """{"unavailable": "no_payday", "message": "No regular payday has been found yet."}""",
            )
        assertEquals("No regular payday has been found yet.", ToolStep.of(noPayday).unavailable)
    }

    @Test
    fun `Valo's mood follows what the chat is doing`() {
        assertEquals(ValoMood.Idle, ChatUiState(status = AssistantStatus.Ready).mood)
        assertEquals(ValoMood.Listening, ChatUiState(status = AssistantStatus.Ready, input = "How").mood)
        assertEquals(ValoMood.Thinking, AssistantPreviewData.checking.mood)
        assertEquals(ValoMood.Speaking, ChatUiState(phase = ChatPhase.Answering).mood)
        assertEquals(
            ValoMood.Resting,
            ChatUiState(status = AssistantStatus.Resting(RestReason.NO_MODEL), input = "x").mood,
        )
    }

    @Test
    fun `nothing can be sent while busy or empty, but resting Valo Lite answers`() {
        assertTrue(ChatUiState(status = AssistantStatus.Ready, input = "Hi").canSend)
        assertFalse(ChatUiState(status = AssistantStatus.Ready, input = " ").canSend)
        assertFalse(ChatUiState(status = AssistantStatus.Ready, input = "Hi", phase = ChatPhase.Preparing).canSend)
        // #243 QA-23: no longer a dead end without the model.
        assertTrue(ChatUiState(status = AssistantStatus.Resting(RestReason.FAILED), input = "Hi").canSend)
        assertTrue(ChatUiState(status = AssistantStatus.Resting(RestReason.NO_MODEL), input = "Hi").canSend)
    }
}

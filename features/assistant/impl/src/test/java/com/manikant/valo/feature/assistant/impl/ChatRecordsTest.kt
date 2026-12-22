package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.Grounding
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.model.ChatRecord
import com.manikant.valo.domain.tools.ArgProblem
import com.manikant.valo.domain.tools.InvalidCall
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatRecordsTest {

    private fun roundTrip(message: ChatMessage) = ChatRecords.read(ChatRecords.of(message))

    @Test
    fun `an answer comes back with its tool runs, terms and grounding, no longer streaming`() {
        val answer = (AssistantPreviewData.fuzzy.messages.last() as ChatMessage.FromValo)
            .copy(streaming = true, grounding = Grounding.TEMPLATE)
        assertEquals(answer.copy(streaming = false), roundTrip(answer))
    }

    @Test
    fun `questions, stopped messages, notes, failures and rejected runs come back as they were`() {
        val rejected = ToolOutcome.Rejected(
            ToolCall("spend_summary"),
            InvalidCall("spend_summary", listOf(ArgProblem("period", "unknown", listOf("this_month")))),
        )
        val messages = listOf(
            ChatMessage.FromUser(0, "Should I buy term insurance?"),
            ChatMessage.FromValo(
                1,
                streaming = false,
                guarded = GateVerdict.OutOfScope(AdviceTopic.INSURANCE),
                scamHelp = ScamText("scam_help_in", "1930", "cybercrime.gov.in"),
            ),
            ChatMessage.FromValo(
                3,
                streaming = false,
                guarded = GateVerdict.Scam("scam-kyc"),
                scamHelp = ScamText.GENERIC,
            ),
            ChatMessage.FromValo(5, streaming = false, savedNote = "Gym is a yearly plan"),
            ChatMessage.FromValo(7, text = "Most of", streaming = false, stopped = true),
            ChatMessage.FromValo(9, streaming = false, failure = FailureReason.UNGROUNDED, toolRuns = listOf(rejected)),
        )
        messages.forEach { assertEquals(it, roundTrip(it)) }
    }

    @Test
    fun `a record it can't read is skipped`() {
        assertNull(ChatRecords.read(ChatRecord(0, "not json")))
        assertNull(ChatRecords.read(ChatRecord(1, """{"from":"someone else"}""")))
    }
}

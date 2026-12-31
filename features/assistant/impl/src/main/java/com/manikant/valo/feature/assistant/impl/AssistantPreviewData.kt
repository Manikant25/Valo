package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.core.data.assistant.RestReason
import com.manikant.valo.domain.tools.ResolvedTerm
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Synthetic chats for previews and tests: no real data. */
internal object AssistantPreviewData {

    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    val spendRun = ToolOutcome.Done(
        ToolCall(
            "get_total_spend",
            json("""{"range": "this_month", "view": "spent", "group_by": "category"}"""),
        ),
        json(
            """{"currency": "INR", "range": "this_month", "period": "1 Dec – 19 Dec", "view": "spent",
               "total": "₹21,300", "transaction_count": 42, "coverage_pct": 92,
               "by_category": [{"name": "travel", "amount": "₹9,000"}, {"name": "emi_loans", "amount": "₹8,500"}]}""",
        ),
    )

    val answered = ChatUiState(
        status = AssistantStatus.Ready,
        messages = listOf(
            ChatMessage.FromUser(0, "How much did I spend this month?"),
            ChatMessage.FromValo(
                id = 1,
                text = "You've spent ₹21,300 this month so far. The biggest parts are travel at ₹9,000 " +
                    "and your phone EMI at ₹8,500.",
                streaming = false,
                toolRuns = listOf(spendRun),
            ),
        ),
    )

    val foodTerm = ResolvedTerm(
        concept = "food",
        phrase = "food",
        categories = listOf("food_delivery", "dining_out", "groceries"),
        merchants = emptyList(),
    )

    val foodRun = ToolOutcome.Done(
        ToolCall(
            "get_total_spend",
            json(
                """{"range": "this_month", "view": "spent",
                   "filter": {"categories": ["food_delivery", "dining_out", "groceries"]}}""",
            ),
        ),
        json(
            """{"currency": "INR", "range": "this_month", "period": "1 Dec – 19 Dec", "view": "spent",
               "total": "₹6,300", "transaction_count": 18}""",
        ),
    )

    /** An answer to a fuzzy question, with its filter chip. */
    val fuzzy = ChatUiState(
        status = AssistantStatus.Ready,
        messages = listOf(
            ChatMessage.FromUser(0, "How much did I spend on food this month?"),
            ChatMessage.FromValo(
                id = 1,
                text = "You've spent ₹6,300 on food this month, across 18 payments.",
                streaming = false,
                toolRuns = listOf(foodRun),
                terms = listOf(foodTerm),
            ),
        ),
    )

    val checking = ChatUiState(
        status = AssistantStatus.Ready,
        phase = ChatPhase.Checking("get_owed"),
        messages = listOf(
            ChatMessage.FromUser(0, "What do I owe on my cards?"),
            ChatMessage.FromValo(1),
        ),
    )

    val failed = ChatUiState(
        status = AssistantStatus.Ready,
        messages = listOf(
            ChatMessage.FromUser(0, "Kitna bacha?"),
            ChatMessage.FromValo(1, streaming = false, failure = FailureReason.MALFORMED_REPLY),
        ),
    )

    val empty = ChatUiState(status = AssistantStatus.Asleep)

    val resting = ChatUiState(status = AssistantStatus.Resting(RestReason.NO_MODEL))

    /** Valo Lite (#243 QA-23): a question it can't answer without the model, declined with the download. */
    val liteDecline = ChatUiState(
        status = AssistantStatus.Resting(RestReason.NO_MODEL),
        messages = listOf(
            ChatMessage.FromUser(0, "Am I spending more on food than usual?"),
            ChatMessage.FromValo(1, streaming = false, failure = FailureReason.MODEL_UNAVAILABLE),
        ),
    )
}

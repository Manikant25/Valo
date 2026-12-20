package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** One bubble in the chat. */
internal sealed interface ChatMessage {
    val id: Long

    data class FromUser(override val id: Long, val text: String) : ChatMessage

    /**
     * Valo's answer. [text] grows while [streaming]; [toolRuns] say how it was worked out. A
     * [failure] or [stopped] answer keeps whatever text had arrived.
     */
    data class FromValo(
        override val id: Long,
        val text: String = "",
        val streaming: Boolean = true,
        val toolRuns: List<ToolOutcome> = emptyList(),
        val failure: FailureReason? = null,
        val stopped: Boolean = false,
    ) : ChatMessage {
        val basis: AnswerBasis get() = AnswerBasis.of(toolRuns)

        /** A complete answer, worth sending back as history. */
        val finished: Boolean get() = !streaming && failure == null && !stopped && text.isNotBlank()
    }
}

/** What Valo is doing for the current question. */
internal sealed interface ChatPhase {
    data object Idle : ChatPhase

    /** Loading the model into memory. */
    data object Preparing : ChatPhase

    /** A tool is running: "checking your data". */
    data class Checking(val tool: String) : ChatPhase

    /** The answer is streaming in. */
    data object Answering : ChatPhase

    val busy: Boolean get() = this != Idle
}

/** K-01's state. */
internal data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val phase: ChatPhase = ChatPhase.Idle,
    val status: AssistantStatus = AssistantStatus.Asleep,
    val input: String = "",
) {
    val resting: Boolean get() = status is AssistantStatus.Resting

    /** Valo's mood follows the app's state, never the answer's wording (APP_SPEC §1). */
    val mood: ValoMood
        get() = when {
            resting -> ValoMood.Resting
            phase is ChatPhase.Preparing || phase is ChatPhase.Checking -> ValoMood.Thinking
            phase is ChatPhase.Answering -> ValoMood.Speaking
            input.isNotBlank() -> ValoMood.Listening
            else -> ValoMood.Idle
        }

    val canSend: Boolean get() = !resting && !phase.busy && input.isNotBlank()
}

/**
 * "Based on N transactions" and the coverage note under an answer (K-01), read from the tool
 * results it used: the largest transaction count any result gives, and the lowest coverage.
 */
internal data class AnswerBasis(val transactions: Int?, val coveragePercent: Int?) {
    val isEmpty: Boolean get() = transactions == null && coveragePercent == null

    companion object {
        fun of(runs: List<ToolOutcome>): AnswerBasis {
            val results = runs.filterIsInstance<ToolOutcome.Done>().map { it.json }
            return AnswerBasis(
                transactions = results.mapNotNull { it.int("transaction_count") ?: it.int("matching") }.maxOrNull(),
                coveragePercent = results.mapNotNull { it.int("coverage_pct") }.minOrNull(),
            )
        }
    }
}

/**
 * One step of "How Valo got this" (K-02), in the terms the sheet puts into words: which tool, for
 * which period, grouped how and filtered by what. [rejected] steps had arguments that didn't fit
 * and ran nothing; [unavailable] steps found nothing to work with (no payday yet, …).
 */
internal data class ToolStep(
    val tool: String,
    val period: String?,
    val groupBy: String?,
    val filter: List<String>,
    val rejected: Boolean,
    val unavailable: String?,
    /** The raw call and result, shown only in debuggable builds. */
    val raw: String,
) {
    companion object {
        fun of(run: ToolOutcome): ToolStep {
            val args = run.call.args
            val result = run.json
            return ToolStep(
                tool = run.call.name,
                period = result.text("period") ?: listOfNotNull(result.text("period_a"), result.text("period_b"))
                    .takeIf { it.isNotEmpty() }?.joinToString(" / "),
                groupBy = args.text("group_by"),
                filter = (args["filter"] as? JsonObject)?.values.orEmpty()
                    .flatMap { (it as? JsonArray).orEmpty() }
                    .mapNotNull { (it as? JsonPrimitive)?.content },
                rejected = run is ToolOutcome.Rejected,
                unavailable = result.text("message")?.takeIf { result.containsKey("unavailable") },
                raw = run.call.toJson().toString() + "\n→ " + result.toString(),
            )
        }
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

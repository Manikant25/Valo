package com.manikant.valo.feature.assistant.impl

import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.Grounding
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.data.assistant.AssistantStatus
import com.manikant.valo.core.data.assistant.RestReason
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.domain.tools.FilterKey
import com.manikant.valo.domain.tools.ResolvedTerm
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
     * Valo's answer. [text] grows while [streaming]; [toolRuns] say how it was worked out and
     * [terms] which fuzzy words became filters. A [failure] or [stopped] answer keeps whatever
     * text had arrived. [savedNote] is set when the message was a note to remember, not a
     * question: the bubble confirms it instead of answering. A [guarded] message gets the fixed
     * scam help or decline, never the model's words; a [Grounding.TEMPLATE] answer says so.
     */
    data class FromValo(
        override val id: Long,
        val text: String = "",
        val streaming: Boolean = true,
        val toolRuns: List<ToolOutcome> = emptyList(),
        val failure: FailureReason? = null,
        val stopped: Boolean = false,
        val terms: List<ResolvedTerm> = emptyList(),
        val savedNote: String? = null,
        /** What the safety gate stopped this message as; the bubble shows the fixed text for it. */
        val guarded: GateVerdict? = null,
        val scamHelp: ScamText? = null,
        val grounding: Grounding = Grounding.FIRST_TRY,
    ) : ChatMessage {
        val basis: AnswerBasis get() = AnswerBasis.of(toolRuns)

        /**
         * The result card for a complete answer, from this answer's own tool runs. None while it
         * streams, for a failed, stopped or guarded message, or a saved note.
         */
        val card: ResultCard?
            get() = if (settled && guarded == null && savedNote == null) ResultCard.of(toolRuns) else null

        /** Done streaming, neither failed nor stopped. */
        private val settled: Boolean get() = !streaming && failure == null && !stopped

        /**
         * The fuzzy terms to show as filter chips (K-01): those standing for more than one thing
         * (or edited) whose values a tool actually ran with.
         */
        val filterTerms: List<ResolvedTerm>
            get() {
                val used = toolRuns.filterIsInstance<ToolOutcome.Done>().flatMap { it.filterValues() }.toSet()
                return terms.filter { term -> term.fuzzy && term.values.any { it in used } }
            }

        /** A complete answer, worth sending back as history. */
        val finished: Boolean get() = !streaming && failure == null && !stopped && text.isNotBlank()
    }
}

/** What Valo is doing for the current question. */
internal sealed interface ChatPhase {
    data object Idle : ChatPhase

    /** Loading the model into memory. */
    data object Preparing : ChatPhase

    /** Loading the model again after its process stopped; the question is asked again. */
    data object Restarting : ChatPhase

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
    /** False until the stored chat has been read back; nothing is asked before that. */
    val ready: Boolean = true,
    /** The open conversation, once saved; null for a new chat. */
    val conversationId: Long? = null,
    /**
     * A question was left running when Valo went to the background (#292): back in the chat, Valo
     * may offer, once, to say when an answer is ready.
     */
    val leftRunning: Boolean = false,
) {
    val resting: Boolean get() = status is AssistantStatus.Resting

    /** Why Valo rests, or null while it doesn't. */
    val restReason: RestReason? get() = (status as? AssistantStatus.Resting)?.reason

    /** Valo's mood follows the app's state, never the answer's wording (APP_SPEC §1). */
    val mood: ValoMood
        get() = when {
            resting -> ValoMood.Resting

            phase is ChatPhase.Preparing || phase is ChatPhase.Restarting || phase is ChatPhase.Checking ->
                ValoMood.Thinking

            phase is ChatPhase.Answering -> ValoMood.Speaking

            input.isNotBlank() -> ValoMood.Listening

            else -> ValoMood.Idle
        }

    /** Resting included: with no model Valo Lite answers plain questions and declines the rest (#243 QA-23). */
    val canSend: Boolean get() = ready && !phase.busy && input.isNotBlank()

    /** The answer whose filter can be edited and worked out again: the last one, once it's done. */
    val editableAnswerId: Long?
        get() = (messages.lastOrNull() as? ChatMessage.FromValo)
            ?.takeIf { !resting && !phase.busy && it.finished }
            ?.id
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

/** The categories and merchants a call's filter held when it ran. */
private fun ToolOutcome.filterValues(): List<String> {
    val filter = call.args["filter"] as? JsonObject ?: return emptyList()
    return listOf(FilterKey.CATEGORIES, FilterKey.MERCHANTS).flatMap { key ->
        (filter[key.wire] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
    }
}

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

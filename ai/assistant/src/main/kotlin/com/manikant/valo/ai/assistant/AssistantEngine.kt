package com.manikant.valo.ai.assistant

import com.manikant.valo.domain.tools.QuestionTerms
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolLedger
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.coroutines.flow.Flow

/** A question for the assistant, with the chat so far (oldest first). */
data class AssistantRequest(
    val question: String,
    val history: List<ChatTurn> = emptyList(),
    /**
     * What the user took out of the question's fuzzy terms with the filter chip: concept →
     * excluded categories and merchants ("food" → groceries).
     */
    val termEdits: Map<String, Set<String>> = emptyMap(),
)

/** A finished answer and what it was built from, for the "How Valo got this" sheet and the grounding check. */
data class AssistantAnswer(
    val text: String,
    /** Every tool call this question ran, in order, with what it returned. */
    val toolRuns: List<ToolOutcome>,
    /** The snapshot, examples and notes the prompt carried. */
    val context: TurnContext,
    /** How it passed the grounding check: first time, after the retry, or as the template. */
    val grounding: Grounding = Grounding.FIRST_TRY,
)

/** Why a question got no answer from the model. The chat then shows a template answer or asks again. */
enum class FailureReason {
    /** The model's reply looked like a tool call but wasn't one, twice. */
    MALFORMED_REPLY,

    /** The model's tool arguments were invalid, and invalid again after the error was fed back. */
    INVALID_ARGUMENTS,

    /** The model kept calling tools after its last allowed call. */
    TOO_MANY_TOOL_CALLS,

    /** The model replied with nothing. */
    EMPTY_ANSWER,

    /** Both answers had numbers no source gives, and no tool result could stand in for them. */
    UNGROUNDED,

    /** There is no model to ask: lite mode (not downloaded, no runtime, or it failed to load). */
    MODEL_UNAVAILABLE,

    /** The runtime failed while answering. */
    MODEL_ERROR,
}

/** What happens while a question is answered, in order; the chat screen draws its states from these. */
sealed interface AssistantEvent {
    /** The model is being loaded into memory (seconds, first question after launch or backgrounding). */
    data object PreparingModel : AssistantEvent

    /**
     * The model's process stopped (the phone needed its memory) and is being started again: the
     * model loads anew and the question is asked again from the start. What arrived so far for
     * this question (text, tool runs) is no longer it; the rest follows as for a new question.
     */
    data object RestartingModel : AssistantEvent

    /** A tool is about to run: "checking your data". */
    data class CheckingData(val call: ToolCall) : AssistantEvent

    data class ToolFinished(val outcome: ToolOutcome) : AssistantEvent

    /** More of the answer's text, as it is generated. */
    data class AnswerDelta(val text: String) : AssistantEvent

    /**
     * The text streamed since the last tool step wasn't the answer: the model was explaining
     * before a tool call ("Let me check… {"tool": …}"). Drop it; the answer comes later.
     */
    data object AnswerRetracted : AssistantEvent

    /** The complete answer. The last event of a successful question. */
    data class Answered(val answer: AssistantAnswer) : AssistantEvent

    /**
     * The message asked Valo to remember something ([NoteCommand]), and the note was saved: [text]
     * is the note as kept, [id] its id for editing or deleting. The last event; no model ran.
     */
    data class NoteSaved(val id: String, val text: String) : AssistantEvent

    /**
     * The [SafetyGate] stopped the message before the model: the chat shows the fixed scam help
     * ([help]) or the fixed decline for the advice asked. The last event.
     */
    data class Guarded(val verdict: GateVerdict, val help: ScamText) : AssistantEvent

    /** No answer. The last event of a failed question; [toolRuns] still say what ran. */
    data class Failed(val reason: FailureReason, val toolRuns: List<ToolOutcome>) : AssistantEvent
}

/**
 * Question in, answer out (PROJECT §4 `AssistantEngine`). [LocalModelEngine] runs the on-device
 * model; system-model backends may come later behind the same interface.
 */
interface AssistantEngine {

    /**
     * Answers [request]. Collecting starts the question; cancelling the collector stops it (the
     * stop button) and costs only that question. One question runs at a time: a second waits.
     */
    fun ask(request: AssistantRequest): Flow<AssistantEvent>

    /**
     * Frees the model's memory, e.g. when the app goes to the background. Stops a question that is
     * running (its collector is cancelled). The next question loads the model again.
     */
    suspend fun release()

    /**
     * The user is about to ask (they started typing): get ready so the question doesn't wait, by
     * loading the model and opening the next question's session now (#282). Does nothing while a
     * question runs, or where there is nothing to prepare.
     */
    suspend fun prepare() = Unit
}

/** The ledger the tools read, as of now. Read once per question. */
fun interface ToolLedgerSource {
    suspend fun current(): ToolLedger
}

/**
 * The prompt's context for a question: snapshot, resolved terms, examples and notes.
 * [SnapshotContextSource] builds them; [BASIC] carries only today's date and [BASIC_EXAMPLES].
 */
fun interface TurnContextSource {
    suspend fun contextFor(question: String, ledger: ToolLedger): TurnContext

    /** [question]'s resolved terms alone: a follow-up that names none keeps an earlier question's. */
    suspend fun termsFor(question: String, ledger: ToolLedger): QuestionTerms = contextFor(question, ledger).terms

    /**
     * The ledger changed: work out now what every question's context over [ledger] needs and only
     * the ledger decides (the money snapshot, the payee names), so a question finds it ready (#282).
     */
    suspend fun prepare(ledger: ToolLedger) = Unit

    companion object {
        /**
         * Three fixed examples in place of the retrieved ones, covering what small models got wrong
         * on the Fold4: a period ("this month", not today), the `spent` view and plural filter lists.
         */
        val BASIC_EXAMPLES: List<FewShotExample> = listOf(
            // get_total_spend, not get_recurring: a recurring series needs months of history.
            FewShotExample(
                "How much EMI am I paying?",
                """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", """ +
                    """"filter": {"categories": ["emi_loans"]}}}""",
            ),
            FewShotExample(
                "How much did I spend on food?",
                """{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent", """ +
                    """"filter": {"categories": ["food_delivery", "dining_out", "groceries"]}}}""",
            ),
            FewShotExample("What do I owe on my cards?", """{"tool": "get_owed", "args": {}}"""),
        )

        val BASIC = TurnContextSource { _, ledger -> TurnContext(today = ledger.today, examples = BASIC_EXAMPLES) }
    }
}

/**
 * The fixed scam help for the active regions (PROJECT §9): the string the app shows ([textKey])
 * and the helpline and reporting site it names, when the region has them.
 */
data class ScamText(val textKey: String, val helpline: String? = null, val reportSite: String? = null) {
    companion object {
        /** No pack, or several: never share an OTP, call the number on your card, report to the police. */
        val GENERIC = ScamText("scam_help_generic")
    }
}

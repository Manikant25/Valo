package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.ai.assistant.FailureReason
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.LocalModelEngine
import com.manikant.valo.ai.assistant.NoteCommand
import com.manikant.valo.ai.assistant.NoteSource
import com.manikant.valo.ai.assistant.SnapshotContextSource
import com.manikant.valo.ai.assistant.TermSource
import com.manikant.valo.ai.assistant.ToolLedgerSource
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.remote.LlmProcessDiedException
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.fixtureGapAnchors
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.tools.AssistantLedger
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Month
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** Whether Valo can answer open questions right now. */
sealed interface AssistantStatus {
    /** Lite mode: no model to ask ([reason]). Valo rests; suggested questions still work later via templates. */
    data class Resting(val reason: RestReason) : AssistantStatus

    /** The model is there but not in memory; the first question loads it (seconds). */
    data object Asleep : AssistantStatus

    data object Loading : AssistantStatus

    data object Ready : AssistantStatus
}

/** Why Valo rests. */
enum class RestReason {
    /** The model file isn't on the phone, or this build has no runtime. */
    NO_MODEL,

    /** The model is there but couldn't be used (wrong file, no backend loaded, it failed while running). */
    FAILED,
}

/**
 * The assistant as the chat screen sees it (APP_SPEC K-01): on-device answers over the pipeline's
 * ledger, with the model shared with extraction.
 */
interface AssistantRuntime {
    /** The status as it changes, starting with the current one. */
    val status: Flow<AssistantStatus>

    val currentStatus: AssistantStatus

    /**
     * Answers [request], with results written in [numbering]. Ends with [AssistantEvent.Answered]
     * or [AssistantEvent.Failed] ([FailureReason.MODEL_UNAVAILABLE] in lite mode). A message that
     * asks Valo to remember something is saved as a note instead, without the model (so in lite
     * mode too), and ends with [AssistantEvent.NoteSaved]. Before both, the safety gate may stop
     * it with [AssistantEvent.Guarded] (a scam, or advice Valo doesn't give). Cancelling the
     * collector stops it.
     */
    fun ask(request: AssistantRequest, numbering: NumberingStyle): Flow<AssistantEvent>

    /**
     * The app went to the background: stop a running question and close the chat's sessions, free
     * the embedding model, and free the model unless extraction is using it right now.
     */
    suspend fun onBackground()
}

/**
 * [AssistantRuntime] on the [ExtractionModelHost]'s model: one copy in memory for extraction and
 * chat. A [LocalModelEngine] is made for each loaded model and never unloads it itself
 * (`unloadOnRelease = false`); the host does.
 */
internal class OnDeviceAssistantRuntime(
    private val host: ExtractionModelHost,
    /** The pipeline's state: the ledger the tools read, and whether extraction is running. */
    private val pipeline: StateFlow<PipelineState>,
    private val clock: Clock,
    private val toolDispatcher: CoroutineDispatcher,
    /** The few-shot examples; null keeps the three fixed ones. */
    private val examples: PackExampleSelector? = null,
    /** The fuzzy terms questions are resolved against. */
    private val terms: TermSource = TermSource.CORE,
    /** The user's notes: saved from "remember that…" messages, and the relevant ones put in prompts. */
    private val notes: NoteRepository? = null,
    /** Finds "remember that…" in a message, with the active packs' cues. */
    private val noteCommands: NoteCommandSource = NoteCommandSource.CORE,
    /** Stops scams and advice questions before anything else (PROJECT §9). */
    private val safety: SafetySource = SafetySource.CORE,
    /** The goals set up in Plan, which `get_goal_status` and the money snapshot read. */
    private val goals: GoalSource = GoalSource.NONE,
    /** Where a failed question's cause goes: logcat on the phone. */
    private val log: ChatFailureLog = ChatFailureLog.NONE,
    /** The active packs, for the region's financial year; null reads it as the calendar year. */
    private val regions: RegionPackSource? = null,
) : AssistantRuntime {

    override val status: Flow<AssistantStatus> = host.status.map { it.toAssistantStatus() }.distinctUntilChanged()

    override val currentStatus: AssistantStatus get() = host.status.value.toAssistantStatus()

    private val lock = Mutex()
    private var current: Pair<LlmEngine, LocalModelEngine>? = null

    @Volatile
    private var numbering: NumberingStyle = NumberingStyle.International

    private val ledgers = ToolLedgerSource { pipelineLedger() }

    /**
     * Kept across engines, so a reloaded model reuses the snapshot until the ledger changes. Goals
     * are part of the ledger, so adding, changing or removing one rebuilds it too.
     */
    private val contexts = run {
        val noteTexts = notes?.let { store -> NoteSource { store.all().map { it.text } } } ?: NoteSource.NONE
        examples?.let { SnapshotContextSource(it, terms, noteTexts) }
            ?: SnapshotContextSource(terms = terms, notes = noteTexts)
    }

    /** A runtime failure ends the question (and puts the host in lite mode), never the app. */
    override fun ask(request: AssistantRequest, numbering: NumberingStyle): Flow<AssistantEvent> = flow {
        // A filter-chip edit works out again an answer that already passed the gate, and is never a note.
        val fresh = request.termEdits.isEmpty()
        if (fresh) {
            val current = safety.current()
            val verdict = current.gate.check(request.question)
            if (verdict != GateVerdict.Pass) {
                emit(AssistantEvent.Guarded(verdict, current.help))
                return@flow
            }
        }
        val note = if (fresh) notes?.let { noteCommands.command().noteIn(request.question) } else null
        if (note != null) {
            val saved = checkNotNull(notes).add(note)
            emit(AssistantEvent.NoteSaved(saved.id, saved.text))
            return@flow
        }
        this@OnDeviceAssistantRuntime.numbering = numbering
        if (host.loadedEngine == null && currentStatus !is AssistantStatus.Resting) {
            emit(AssistantEvent.PreparingModel)
        }
        val engine = engine()
        if (engine == null) {
            emit(AssistantEvent.Failed(FailureReason.MODEL_UNAVAILABLE, emptyList()))
            return@flow
        }
        emitAll(answer(engine, request, retry = true))
    }

    /**
     * [request] on [engine]. The model's process can be stopped by Android while it answers (low
     * memory on the phone): the question is then asked once more on a new process, after taking
     * back what was shown, instead of ending in "something went wrong". Any other runtime failure
     * ends the question as before. Every failure is logged with its kind, never with the user's words.
     */
    private fun answer(engine: LocalModelEngine, request: AssistantRequest, retry: Boolean): Flow<AssistantEvent> =
        engine.ask(request).catch { error ->
            if (error is CancellationException || error is Error) throw error
            log.failure(error, retried = !retry)
            host.failedWhileRunning(error)
            val again = if (retry && error is LlmProcessDiedException) engine() else null
            if (again == null) {
                emit(AssistantEvent.Failed(FailureReason.MODEL_ERROR, emptyList()))
            } else {
                emit(AssistantEvent.AnswerRetracted)
                emitAll(answer(again, request, retry = false))
            }
        }

    override suspend fun onBackground() {
        lock.withLock {
            current?.second?.release()
            current = null
        }
        examples?.release()
        if (!pipeline.value.modelQueue.running) host.unload()
    }

    /** The engine over the host's loaded model, made again when the host loaded a new one. */
    private suspend fun engine(): LocalModelEngine? {
        val llm = host.engine() ?: return null
        return lock.withLock {
            current?.takeIf { it.first === llm }?.second
                ?: LocalModelEngine(
                    llm,
                    ledgers,
                    contexts = contexts,
                    toolDispatcher = toolDispatcher,
                    unloadOnRelease = false,
                    prepareDispatcher = toolDispatcher,
                ).also { current = llm to it }
        }
    }

    private suspend fun pipelineLedger(): ToolLedger {
        val state = pipeline.value
        val snapshot = state.ledger.snapshot
        // Built as the evals build it (AssistantLedger), so they measure what the phone runs.
        return AssistantLedger.toolLedger(
            snapshot = snapshot,
            today = clock.todayIn(snapshot.zone),
            style = numbering,
            payeeNames = state.ledger.payeeNames(),
            balanceAnchors = state.fixtureGapAnchors(),
            owedAnchors = state.owedAnchors,
            goals = goals.goals(),
            merchantAliases = state.ledger.merchantAliases,
            financialYearStart = regions?.activeRegions()?.financialYearStart ?: Month.JANUARY,
        )
    }
}

internal fun ModelStatus.toAssistantStatus(): AssistantStatus = when (this) {
    is ModelStatus.Lite -> AssistantStatus.Resting(
        when (reason) {
            LiteReason.NoRuntime, LiteReason.NoPrompts, is LiteReason.Missing -> RestReason.NO_MODEL
            else -> RestReason.FAILED
        },
    )

    ModelStatus.Unloaded -> AssistantStatus.Asleep

    ModelStatus.Loading -> AssistantStatus.Loading

    is ModelStatus.Ready -> AssistantStatus.Ready
}

/** The [NoteCommand] for the active packs' languages: [PackNoteCommands] in the app. */
fun interface NoteCommandSource {
    suspend fun command(): NoteCommand

    companion object {
        /** The core's English cues only. */
        val CORE: NoteCommandSource = NoteCommand().let { core -> NoteCommandSource { core } }
    }
}

package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.AssistantAnswer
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
import com.manikant.valo.ai.assistant.TurnContext
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.home.SetAsideSource
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.fixtureGapAnchors
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.Merchant
import com.manikant.valo.domain.engines.SetAsides
import com.manikant.valo.domain.tools.AssistantLedger
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.todayIn
import java.util.concurrent.atomic.AtomicInteger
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

    /**
     * The system asked for memory back (`onTrimMemory`) or the app's UI is hidden: free what is
     * idle (the next question's prepared session, the embedding model, and the model unless
     * extraction is using it). Never while a question runs: then it does nothing, and the model
     * stays for the answer (#287).
     */
    suspend fun trimMemory() = Unit

    /**
     * The user started typing a question: load the model if it's asleep and open the question's
     * session now, so sending doesn't wait for either (#282). Nothing in lite mode. Extraction
     * gives way meanwhile, as it does for a question.
     */
    suspend fun prepare() = Unit

    /**
     * Looks for the model file again while Valo rests without one, so a model downloaded or copied
     * since shows up without restarting the app (#243 QA-24). Doesn't load it. Called whenever the
     * chat comes on screen.
     */
    suspend fun refreshModel() = Unit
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
    /**
     * Where the chat gets ready for the next question whenever the ledger changes (#282): the
     * tools' ledger and what the context needs from it are worked out then, not when the question
     * is asked. Null: worked out on the first question after each change.
     */
    warmScope: CoroutineScope? = null,
    /** The goals' savings and the safety buffer `get_safe_to_spend` keeps back (#243 QA-16). */
    private val setAsides: SetAsideSource = SetAsideSource.NONE,
) : AssistantRuntime {

    override val status: Flow<AssistantStatus> = host.status.map { it.toAssistantStatus() }.distinctUntilChanged()

    override val currentStatus: AssistantStatus get() = host.status.value.toAssistantStatus()

    private val lock = Mutex()
    private var current: Pair<LlmEngine, LocalModelEngine>? = null

    @Volatile
    private var numbering: NumberingStyle = NumberingStyle.International

    /** Questions on the model right now; [trimMemory] leaves everything alone while one runs. */
    private val asking = AtomicInteger()

    private val ledgers = ToolLedgerSource { pipelineLedger() }

    /** The tools' ledger last built, and what it was built from; guarded by [ledgerLock]. */
    private var built: Pair<LedgerInputs, ToolLedger>? = null
    private val ledgerLock = Mutex()

    /**
     * Kept across engines, so a reloaded model reuses the snapshot until the ledger changes. Goals
     * are part of the ledger, so adding, changing or removing one rebuilds it too.
     */
    private val contexts = run {
        val noteTexts = notes?.let { store -> NoteSource { store.all().map { it.text } } } ?: NoteSource.NONE
        examples?.let { SnapshotContextSource(it, terms, noteTexts) }
            ?: SnapshotContextSource(terms = terms, notes = noteTexts)
    }

    init {
        warmScope?.launch {
            pipeline.map { it.ledger }.distinctUntilChanged { a, b -> a === b }.collectLatest { warm() }
        }
    }

    /** Off the chat's path: the next question finds the ledger, the snapshot and the payee names ready. */
    @Suppress("TooGenericExceptionCaught") // Getting ready is best effort; the question builds what's missing.
    private suspend fun warm() {
        try {
            contexts.prepare(pipelineLedger())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The question works it out itself.
        }
    }

    /**
     * A runtime failure ends the question (and puts the host in lite mode), never the app. When the
     * model's process was killed instead (the phone needed memory), the model loads again and the
     * question is asked once more ([AssistantEvent.RestartingModel], #287); a second death ends it
     * with "ask me again", and the next question starts the model again.
     *
     * Runs on [toolDispatcher], whoever collects it (QA-15, #249): the chat collects on the main
     * thread, and the gate's patterns, the tools' ledger (it reads every transaction), the context
     * and the tool runs ran there. Right after a persona load nothing was built yet, so the first
     * question built the whole ledger on the main thread and the phone reported Valo not responding.
     */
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
            // A model killed while idle comes back with "getting ready again", not "waking up".
            emit(if (host.modelLost) AssistantEvent.RestartingModel else AssistantEvent.PreparingModel)
        }
        asking.incrementAndGet()
        try {
            // Extraction finishing meanwhile leaves the model to this question.
            host.inUse { answer(request, mayRetry = true) }
        } finally {
            asking.decrementAndGet()
        }
    }.flowOn(toolDispatcher)

    /**
     * [request] on the model. The model's process can be stopped by Android while it answers (low
     * memory on the phone), or the model can go from under the question: it is then asked once more
     * on a new process if [mayRetry], after taking back what was shown. Any other runtime failure
     * ends the question as before. Every failure is logged with its kind, never with the user's words.
     */
    private suspend fun FlowCollector<AssistantEvent>.answer(request: AssistantRequest, mayRetry: Boolean) {
        val engine = engine()
        if (engine == null) {
            // Resting means no model to ask: Valo Lite answers what it can (#243 QA-23). Otherwise
            // the model is only paused (killed too often).
            if (currentStatus is AssistantStatus.Resting) {
                lite(request)
            } else {
                emit(AssistantEvent.Failed(FailureReason.MODEL_ERROR, emptyList()))
            }
            return
        }
        var lost = false
        engine.ask(request)
            // The engine loads a model whose process died before the turn began: that's a restart too.
            .map { if (it == AssistantEvent.PreparingModel && host.modelLost) AssistantEvent.RestartingModel else it }
            .catch { error ->
                if (error is CancellationException || error is Error) throw error
                log.failure(error, retried = !mayRetry)
                lost = host.failedWhileRunning(error)
                if (!lost || !mayRetry) emit(AssistantEvent.Failed(FailureReason.MODEL_ERROR, emptyList()))
            }
            .collect { emit(it) }
        if (lost && mayRetry) {
            emit(AssistantEvent.AnswerRetracted)
            emit(AssistantEvent.RestartingModel)
            answer(request, mayRetry = false)
        }
    }

    /**
     * Valo Lite (#243 QA-23, decision D4): with no model, a plain question ([LiteAnswers]) is
     * answered by the app from a tool's result; anything else ends with
     * [FailureReason.MODEL_UNAVAILABLE], which the chat turns into an honest decline with the
     * download button. Lite's questions stand on their own (no "it" or "that"), so an earlier turn
     * can't change what they mean; a filter-chip edit is never Lite's.
     */
    private suspend fun FlowCollector<AssistantEvent>.lite(request: AssistantRequest) {
        val answer = if (request.termEdits.isEmpty()) {
            val ledger = pipelineLedger()
            LiteAnswers.answer(request.question, ledger)?.let { it to ledger.today }
        } else {
            null
        }
        if (answer == null) {
            emit(AssistantEvent.Failed(FailureReason.MODEL_UNAVAILABLE, emptyList()))
            return
        }
        val (lite, today) = answer
        emit(AssistantEvent.CheckingData(lite.run.call))
        emit(AssistantEvent.ToolFinished(lite.run))
        emit(AssistantEvent.Answered(AssistantAnswer(lite.text, listOf(lite.run), TurnContext(today = today))))
    }

    override suspend fun prepare() {
        if (currentStatus is AssistantStatus.Resting) return
        host.inUse { engine()?.prepare() }
    }

    override suspend fun refreshModel() {
        if (currentStatus is AssistantStatus.Resting) host.refresh()
    }

    override suspend fun onBackground() {
        lock.withLock {
            current?.second?.release()
            current = null
        }
        examples?.release()
        if (!pipeline.value.modelQueue.running) host.unload()
    }

    override suspend fun trimMemory() {
        lock.withLock {
            if (asking.get() > 0) return
            current?.second?.release()
            current = null
        }
        examples?.release()
        if (asking.get() == 0 && !pipeline.value.modelQueue.running) host.unload()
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

    /**
     * The tools' ledger, built again only when what it is built from changed: the pipeline's
     * ledger (a new one on every change), the day, the number style, the goals, the financial
     * year or the set-asides. Building it reads every transaction (payee names, payday), which took a noticeable
     * part of a question on the phone (#282).
     */
    internal suspend fun pipelineLedger(): ToolLedger {
        val state = pipeline.value
        val snapshot = state.ledger.snapshot
        val active = regions?.activeRegions()
        val inputs = LedgerInputs(
            state = state,
            today = clock.todayIn(snapshot.zone),
            style = numbering,
            goals = goals.goals(),
            financialYearStart = active?.financialYearStart ?: Month.JANUARY,
            merchantSeeds = active?.merchantSeeds.orEmpty(),
            setAsides = setAsides.setAsides().first(),
        )
        return ledgerLock.withLock {
            built?.takeIf { (last, _) -> last.sameAs(inputs) }?.second
                ?: inputs.build().also { built = inputs to it }
        }
    }

    /** What the tools' ledger is built from. */
    private class LedgerInputs(
        val state: PipelineState,
        val today: LocalDate,
        val style: NumberingStyle,
        val goals: List<Goal>,
        val financialYearStart: Month,
        /** The active packs' merchants and billers, for the kind of each bill ([AssistantLedger.billKinds]). */
        val merchantSeeds: List<Merchant>,
        val setAsides: SetAsides,
    ) {
        /** The pipeline's ledger, anchors and fixture by identity (new on every change), the rest by value. */
        fun sameAs(other: LedgerInputs): Boolean =
            state.ledger === other.state.ledger && state.owedAnchors === other.state.owedAnchors &&
                state.fixture === other.state.fixture && today == other.today && style == other.style &&
                goals == other.goals && financialYearStart == other.financialYearStart &&
                merchantSeeds == other.merchantSeeds &&
                setAsides == other.setAsides

        // Built as the evals build it (AssistantLedger), so they measure what the phone runs.
        fun build(): ToolLedger = AssistantLedger.toolLedger(
            snapshot = state.ledger.snapshot,
            today = today,
            style = style,
            payeeNames = state.ledger.payeeNames(),
            balanceAnchors = state.fixtureGapAnchors(),
            owedAnchors = state.owedAnchors,
            goals = goals,
            merchantAliases = state.ledger.merchantAliases,
            financialYearStart = financialYearStart,
            merchantSeeds = merchantSeeds,
            setAsides = setAsides,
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

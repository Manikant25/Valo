package com.manikant.valo.feature.debug.impl.spotcheck

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.feature.debug.impl.playground.PlaygroundAssets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Clock
import kotlin.time.Instant

/** What a run covers. */
internal enum class SpotCheckScope { All, Questions, Extraction }

/** Which item a running check is on. */
internal data class SpotCheckProgress(val done: Int, val total: Int, val current: String?)

internal sealed interface SubsetState {
    data object Reading : SubsetState

    /** Not packaged: a release build, or the playground's assets are missing. */
    data object Missing : SubsetState

    data class Ready(val questions: Int, val messages: Int) : SubsetState
}

internal data class SpotCheckUiState(
    val subset: SubsetState = SubsetState.Reading,
    val model: ModelStatus = ModelStatus.Unloaded,
    /** The pipeline's background model work is running: a check now would compete with it for the model. */
    val modelWorkRunning: Boolean = false,
    val progress: SpotCheckProgress? = null,
    val questions: List<QuestionResult> = emptyList(),
    val extractions: List<ExtractionResult> = emptyList(),
    /** The JSONL of the last run, written when it ended (or was stopped). */
    val exportedTo: String? = null,
    val error: String? = null,
) {
    val running: Boolean get() = progress != null
    val questionSummary: QuestionSummary get() = QuestionSummary.of(questions)
    val extractionSummary: ExtractionSummary get() = ExtractionSummary.of(extractions)
}

/**
 * The S5 on-device spot check (PLAN §S5): 30 questions and 100 extraction messages through the
 * app's own code on the app's own model ([SpotCheckRunner]), one at a time, then a JSONL and a
 * summary in the app's external files dir for `evals/harness/spot_check.py` to score on a Mac.
 * Every answer and message is synthetic: a generator persona's, never the user's.
 */
@Suppress("LongParameterList") // The runner, its inputs and where its results go.
internal class SpotCheckViewModel(
    runners: SpotCheckRunners,
    private val assets: PlaygroundAssets,
    private val files: SpotCheckFiles,
    private val device: () -> DeviceInfo,
    /** The model and prompt version the host loads: the answer cache's key. */
    private val modelVersion: () -> String,
    repository: PipelineRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: Clock = Clock.System,
) : ViewModel() {

    private val local = MutableStateFlow(SpotCheckUiState())

    val uiState: StateFlow<SpotCheckUiState> =
        combine(local, repository.modelStatus, repository.state) { state, model, pipeline ->
            state.copy(model = model, modelWorkRunning = pipeline.modelQueue.running)
        }.stateIn(viewModelScope, SharingStarted.Eagerly, local.value)

    private val runner = runners.create()
    private var subset: SpotCheckSubset? = null
    private var job: Job? = null

    init {
        viewModelScope.launch {
            val read = withContext(ioDispatcher) {
                assets.read(SpotCheckSubset.FILE)?.let { runCatching { SpotCheckSubset.parse(it) }.getOrNull() }
            }
            subset = read
            local.update {
                it.copy(
                    subset =
                    read?.let { s -> SubsetState.Ready(s.questions.size, s.messages.size) } ?: SubsetState.Missing,
                )
            }
        }
    }

    fun run(scope: SpotCheckScope) {
        val items = subset ?: return
        if (job?.isActive == true) return
        val questions = if (scope == SpotCheckScope.Extraction) emptyList() else items.questions
        val messages = if (scope == SpotCheckScope.Questions) emptyList() else items.messages
        val total = questions.size + messages.size
        local.update {
            it.copy(
                progress = SpotCheckProgress(0, total, null),
                questions = emptyList(),
                extractions = emptyList(),
                exportedTo = null,
                error = null,
            )
        }
        job = viewModelScope.launch {
            val started = clock.now()
            try {
                questions.forEach { question ->
                    step(question.id)
                    val result = runner.ask(question)
                    local.update { it.copy(questions = it.questions + result) }
                }
                messages.forEach { message ->
                    step(message.id)
                    val result = runner.extract(message)
                    local.update { it.copy(extractions = it.extractions + result) }
                }
            } finally {
                withContext(NonCancellable) {
                    val backend = runner.close()
                    val done = local.value.let { it.questions.size + it.extractions.size }
                    export(started, complete = done == total, backend = backend)
                    local.update { it.copy(progress = null) }
                }
            }
        }
    }

    /** Stops after the item that is running; what finished is exported. */
    fun cancel() {
        job?.cancel()
    }

    private fun step(id: String) = local.update { state ->
        state.copy(
            progress = state.progress?.copy(done = state.questions.size + state.extractions.size, current = id),
        )
    }

    @Suppress("TooGenericExceptionCaught") // A failed write is shown, never thrown.
    private suspend fun export(started: Instant, complete: Boolean, backend: String?) {
        val state = local.value
        if (state.questions.isEmpty() && state.extractions.isEmpty()) return
        val finished = clock.now()
        val info = device()
        val summary = buildJsonObject {
            put("started_at", started.toString())
            put("finished_at", finished.toString())
            put("complete", complete)
            put("model", modelVersion())
            put("backend", backend)
            put("device", "${info.manufacturer} ${info.model}")
            put("soc", info.soc)
            put("android", info.android)
            put("app_version", info.appVersion)
            put("subset", SUBSET_PATH)
            putJsonObject("questions") {
                state.questionSummary.toJson().forEach { (key, value) -> put(key, value) }
            }
            putJsonObject("extraction") {
                put("messages", state.extractions.size)
                state.extractionSummary.toJson().forEach { (key, value) -> put(key, value) }
            }
        }
        val rows = state.questions.map { it.row } + state.extractions.map { it.row }
        try {
            val path = withContext(ioDispatcher) { files.write(fileName(started), rows, summary) }
            local.update { it.copy(exportedTo = path) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            local.update { it.copy(error = listOfNotNull(e::class.simpleName, e.message).joinToString(": ")) }
        }
    }

    /** `spotcheck-20261223-101112`, in UTC. */
    private fun fileName(started: Instant): String =
        "spotcheck-" + started.toString().take(STAMP_LENGTH).replace("-", "").replace(":", "").replace('T', '-')

    private companion object {
        const val SUBSET_PATH = "evals/sets/spot_check.jsonl"

        /** `2026-12-23T10:11:12`. */
        const val STAMP_LENGTH = 19
    }
}

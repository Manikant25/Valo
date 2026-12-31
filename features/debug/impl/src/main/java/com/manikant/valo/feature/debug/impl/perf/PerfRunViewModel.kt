package com.manikant.valo.feature.debug.impl.perf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.ExtractionTimingSink
import com.manikant.valo.core.data.llm.ExtractionTimings
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.feature.debug.impl.playground.BackendSettings
import com.manikant.valo.feature.debug.impl.playground.EngineState
import com.manikant.valo.feature.debug.impl.playground.PlaygroundAssets
import com.manikant.valo.feature.debug.impl.playground.PlaygroundEngine
import com.manikant.valo.feature.debug.impl.spotcheck.DeviceInfo
import com.manikant.valo.feature.debug.impl.spotcheck.QuestionResult
import com.manikant.valo.feature.debug.impl.spotcheck.SpotCheckRunners
import com.manikant.valo.feature.debug.impl.spotcheck.SpotCheckSubset
import com.manikant.valo.feature.debug.impl.spotcheck.SpotMessage
import com.manikant.valo.feature.debug.impl.spotcheck.SpotQuestion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Clock
import kotlin.time.Instant

internal enum class PerfPhase { Waiting, Loading, Cooling, Running, Done, Failed }

internal data class PerfRunUiState(
    val name: String? = null,
    val phase: PerfPhase = PerfPhase.Waiting,
    val done: Int = 0,
    val total: Int = 0,
    val last: PerfRow? = null,
    val error: String? = null,
    /** Where the files are, once written. */
    val directory: String? = null,
)

/**
 * A perf run (#41), started by [PerfRunActivity] with the run's extras ([PerfRunConfig]): load the
 * model as asked ([PerfModelOverride]), then ask N of the spot check's questions back to back
 * through its runner, logging time to first token, decode speed, total time, tool selection and
 * the phone's thermal state per question; or, with `mode=extract`, reads synthetic messages through
 * the app's extractor and times each one's parts (#298). When it ends, the app's own model setup is restored and
 * `<name>.done` is written, also when the run failed (the summary says why).
 */
@Suppress("LongParameterList") // The run's inputs, its model, its probe and where its results go.
internal class PerfRunViewModel(
    private val extras: Map<String, String>,
    runners: SpotCheckRunners,
    private val assets: PlaygroundAssets,
    private val host: ExtractionModelHost,
    private val override: PerfModelOverride?,
    /** The Playground's in-process model, for `path=playground`; null where there is none. */
    private val playground: PlaygroundEngine?,
    private val probe: ThermalProbe,
    private val files: PerfFiles,
    private val device: () -> DeviceInfo,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: Clock = Clock.System,
    private val nanoTime: () -> Long = System::nanoTime,
) : ViewModel() {

    private val mutableState = MutableStateFlow(PerfRunUiState())
    val state: StateFlow<PerfRunUiState> = mutableState.asStateFlow()

    private val runner = runners.create()

    init {
        viewModelScope.launch { run() }
    }

    @Suppress("TooGenericExceptionCaught") // Any failure is written to the summary, never thrown.
    private suspend fun run() {
        val started = clock.now()
        val config = try {
            PerfRunConfig.parse(extras)
        } catch (e: IllegalArgumentException) {
            fail(FALLBACK_NAME, started, null, describe(e))
            return
        }
        mutableState.update { it.copy(name = config.out, total = config.count) }
        val facts = RunFacts(config, started)
        try {
            execute(config, facts)
        } catch (e: CancellationException) {
            facts.error = "cancelled"
            throw e
        } catch (e: Exception) {
            facts.error = describe(e)
        } finally {
            withContext(NonCancellable) { finish(facts) }
        }
    }

    private suspend fun execute(config: PerfRunConfig, facts: RunFacts) {
        val subset = withContext(ioDispatcher) { assets.read(SpotCheckSubset.FILE)?.let(SpotCheckSubset::parse) }
        val extracting = config.mode == PerfRunConfig.Mode.EXTRACT
        val questions = if (extracting) emptyList() else PerfQuestions.pick(subset?.questions.orEmpty(), config.count)
        check(extracting || questions.isNotEmpty()) { "No spot-check questions packaged: a debug build carries them" }
        val modelOverride = checkNotNull(override) { "This build has no model override" }

        if (config.delaySeconds > 0) delay(config.delaySeconds * MILLIS_PER_SECOND)
        phase(PerfPhase.Loading)
        host.unload()
        modelOverride.apply(config.override)
        facts.overridden = true
        host.retry()
        facts.modelFile = modelOverride.modelFileName()
        val loadStarted = nanoTime()
        val plainEngine = if (config.path == PerfRunConfig.Path.PLAYGROUND) {
            // One model in memory: the chat's goes before the Playground's loads.
            host.unload()
            loadPlayground(facts)
        } else {
            host.engine()
            facts.modelVersion = host.version
            val status = host.status.value
            facts.backend = (status as? ModelStatus.Ready)?.backend
            checkNotNull(facts.backend) { "Model didn't load: $status" }
            if (config.path == PerfRunConfig.Path.BARE) host.engine() else null
        }
        facts.loadMs = (nanoTime() - loadStarted) / NANOS_PER_MILLI

        phase(PerfPhase.Cooling)
        runner.unconstrained = !config.grammar
        runner.contextReady = config.contextReady
        val plain = PlainTurns(nanoTime)
        val perf = PerfRun(
            { question -> plainEngine?.let { plain.ask(it, question) } ?: ask(config, question) },
            probe,
        )
        val start = perf.coolDown(config.coolSeconds)
        facts.start = start

        phase(PerfPhase.Running)
        host.timings = ExtractionTimingSink(facts::extracted)
        if (extracting) {
            extractions(subset?.messages.orEmpty(), config, facts)
            return
        }
        coroutineScope {
            val backlog = if (config.backlog) startBacklog(subset?.messages.orEmpty(), facts) else null
            try {
                perf.questions(questions, start, config.gapMillis) { row ->
                    facts.rows += row
                    withContext(ioDispatcher) { files.rows(config.out, facts.rows) }
                    mutableState.update { it.copy(done = row.index, last = row) }
                }
            } finally {
                backlog?.cancelAndJoin()
            }
        }
    }

    /**
     * `mode=extract` (#298): [PerfRunConfig.count] extractions back to back through the app's own
     * extractor ([ExtractionModelHost.extractor]: its long-lived parent session, as a backfill reads),
     * cycling through the subset's messages that need the model, with a heat sample after each.
     */
    private suspend fun extractions(messages: List<SpotMessage>, config: PerfRunConfig, facts: RunFacts) {
        val requests = runner.modelRequests(messages)
        check(requests.isNotEmpty()) { "No spot-check message needs the model" }
        repeat(config.count) { i ->
            val (id, request) = requests[i % requests.size]
            facts.extractingId = id
            val extractor = checkNotNull(host.extractor()) { "No model for extraction" }
            extractor.extract(request)
            facts.heatAfterLast(probe.sample())
            withContext(ioDispatcher) { files.extractions(config.out, facts.extractionRows()) }
            mutableState.update { it.copy(done = i + 1) }
        }
    }

    /** Loads the Playground's own engine with its default settings (GPU, MTP on) and returns it. */
    private suspend fun loadPlayground(facts: RunFacts): LlmEngine {
        val engine = checkNotNull(playground) { "This build has no Playground" }
        engine.load(BackendSettings()).join()
        val state = engine.state.value
        check(state is EngineState.Loaded) { "Playground model didn't load: $state" }
        facts.backend = state.model.report.backend
        facts.playground = true
        return state.engine
    }

    /** One question, started as the run asks (#282): warm, with no session ready, or with the model unloaded. */
    private suspend fun ask(config: PerfRunConfig, question: SpotQuestion): QuestionResult {
        when (config.start) {
            PerfRunConfig.Start.WARM -> Unit

            PerfRunConfig.Start.NO_SESSION -> runner.dropSessions()

            PerfRunConfig.Start.COLD -> {
                runner.dropSessions()
                host.unload()
            }
        }
        if (config.warmupMillis > 0) {
            // The user starts typing: the chat gets ready, then the question comes when it's typed.
            runner.prepare()
            delay(config.warmupMillis)
        }
        return runner.ask(question)
    }

    /** The extraction backlog next to the questions, counting what it read; a failure ends it, not the run. */
    private fun CoroutineScope.startBacklog(messages: List<SpotMessage>, facts: RunFacts): Job = launch {
        try {
            runner.backlog(messages) { facts.backlogExtractions++ }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            facts.backlogError = describe(e)
        }
    }

    @Suppress("TooGenericExceptionCaught") // Restoring is best effort; the run's result is written anyway.
    private suspend fun finish(facts: RunFacts) {
        try {
            host.timings = ExtractionTimingSink.NONE
            val extractions = facts.extractionRows()
            if (extractions.isNotEmpty()) withContext(ioDispatcher) { files.extractions(facts.config.out, extractions) }
            runner.close()
            if (facts.playground) playground?.unload()?.join()
            if (facts.overridden) {
                host.unload()
                override?.apply(null)
                host.retry()
            }
        } catch (e: Exception) {
            facts.error = facts.error ?: ("restore: " + describe(e))
        }
        val summary = summary(facts)
        val directory = withContext(ioDispatcher) { files.finish(facts.config.out, summary) }
        mutableState.update {
            it.copy(
                phase = if (facts.error == null) PerfPhase.Done else PerfPhase.Failed,
                error = facts.error,
                directory = directory,
            )
        }
    }

    private suspend fun fail(name: String, started: Instant, config: PerfRunConfig?, error: String) {
        val facts = RunFacts(config ?: PerfRunConfig(out = name), started).also { it.error = error }
        mutableState.update { it.copy(name = name) }
        withContext(NonCancellable) {
            val directory = withContext(ioDispatcher) { files.finish(name, summary(facts)) }
            mutableState.update { it.copy(phase = PerfPhase.Failed, error = error, directory = directory) }
        }
    }

    private fun summary(facts: RunFacts): JsonObject {
        val info = device()
        val config = facts.config
        return buildJsonObject {
            put("name", config.out)
            put("started_at", facts.started.toString())
            put("finished_at", clock.now().toString())
            val done = if (config.mode == PerfRunConfig.Mode.EXTRACT) facts.extractionRows().size else facts.rows.size
            put("complete", facts.error == null && done == config.count)
            put("error", facts.error)
            putJsonObject("config") {
                put("backend", config.backendLabel)
                put("model", config.modelFile)
                put("mtp", config.speculativeDecoding?.let { if (it) "on" else "off" } ?: "default")
                put("count", config.count)
                put("delay_s", config.delaySeconds)
                put("cool_s", config.coolSeconds)
                put("gap_ms", config.gapMillis)
                put("start", config.start.key)
                put("grammar", if (config.grammar) "on" else "off")
                put("backlog", if (config.backlog) "on" else "off")
                put("path", config.path.key)
                put("warmup_ms", config.warmupMillis)
                put("context_ready", if (config.contextReady) "on" else "off")
                put("mode", config.mode.key)
            }
            if (config.backlog) {
                put("backlog_extractions", facts.backlogExtractions)
                put("backlog_error", facts.backlogError)
            }
            put("backend", facts.backend)
            put("model_file", facts.modelFile)
            put("model_version", facts.modelVersion)
            put("load_ms", facts.loadMs)
            put("device", "${info.manufacturer} ${info.model}")
            put("soc", info.soc)
            put("android", info.android)
            put("app_version", info.appVersion)
            putJsonObject("metrics") {
                PerfSummary(facts.rows, facts.start).toJson().forEach { (key, value) -> put(key, value) }
            }
            facts.extractionRows().takeIf { it.isNotEmpty() }?.let { rows ->
                put("extraction", ExtractionSummary(rows).toJson())
            }
        }
    }

    private fun phase(phase: PerfPhase) = mutableState.update { it.copy(phase = phase) }

    /** What a run learnt on its way, for the summary. */
    private class RunFacts(val config: PerfRunConfig, val started: Instant) {
        val rows = mutableListOf<PerfRow>()
        var start: ThermalSample? = null
        var backend: String? = null
        var modelFile: String? = null
        var modelVersion: String? = null
        var loadMs: Long? = null
        var overridden = false
        var playground = false
        var error: String? = null

        @Volatile
        var backlogExtractions = 0

        @Volatile
        var backlogError: String? = null

        /** The message `mode=extract` is reading; null for the backlog's. */
        @Volatile
        var extractingId: String? = null

        private val extractions = mutableListOf<ExtractionRow>()

        /** The extractor's sink: on its own thread, next to the questions for the backlog. */
        fun extracted(timings: ExtractionTimings) = synchronized(extractions) {
            extractions += ExtractionRow(extractions.size + 1, extractingId, timings)
        }

        fun heatAfterLast(sample: ThermalSample) = synchronized(extractions) {
            extractions.lastOrNull()?.let { extractions[extractions.lastIndex] = it.copy(after = sample) }
        }

        fun extractionRows(): List<ExtractionRow> = synchronized(extractions) { extractions.toList() }
    }

    private companion object {
        const val FALLBACK_NAME = "perf-invalid"
        const val MILLIS_PER_SECOND = 1_000L
        const val NANOS_PER_MILLI = 1_000_000L

        fun describe(error: Throwable): String =
            listOfNotNull(error::class.simpleName, error.message).joinToString(": ")
    }
}

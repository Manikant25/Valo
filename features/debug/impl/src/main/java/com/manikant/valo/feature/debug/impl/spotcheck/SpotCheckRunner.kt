package com.manikant.valo.feature.debug.impl.spotcheck

import com.manikant.valo.ai.assistant.AssistantEvent
import com.manikant.valo.ai.assistant.AssistantRequest
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.GroundingChecker
import com.manikant.valo.ai.assistant.LocalModelEngine
import com.manikant.valo.ai.assistant.QuestionTimings
import com.manikant.valo.ai.assistant.SnapshotContextSource
import com.manikant.valo.ai.assistant.TermSource
import com.manikant.valo.ai.assistant.ToolLedgerSource
import com.manikant.valo.core.data.assistant.PackExampleSelector
import com.manikant.valo.core.data.assistant.SafetySource
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.ExtractionPromptSource
import com.manikant.valo.core.data.llm.ModelStatus
import com.manikant.valo.core.data.llm.OnDeviceLlmExtractor
import com.manikant.valo.core.data.pipeline.PersonaToolLedgers
import com.manikant.valo.domain.ingest.IngestConfig
import com.manikant.valo.domain.ingest.IngestPipeline
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.tools.ToolLedger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Runs the spot check's items through the app's own code on the app's own model, one at a time:
 *
 * - **Questions:** the chat's safety gate, then the chat's tool loop ([LocalModelEngine]) on the
 *   model the [host] shares with extraction, with the prompt context the chat builds
 *   ([SnapshotContextSource]: snapshot, fuzzy terms, retrieved examples) over a generator
 *   persona's ledger ([PersonaToolLedgers]), never the user's. No notes: the user's would leak
 *   into a persona's prompt. The final answer is checked for unbacked numbers as the evals do.
 * - **Extraction:** a fresh ingest pipeline per message, as a backfill reads it: templates first,
 *   then, for a message they can't read, the pipeline's model request on the extraction prompt
 *   ([OnDeviceLlmExtractor]) and its answer through the validator.
 *
 * Every model turn is timed ([TimedLlmEngine]). Each item's result is a line of the export, in
 * the shape `evals/harness/spot_check.py` scores. A runtime error ends the item, not the run.
 */
@Suppress("LongParameterList", "TooManyFunctions") // As :app wires the chat and pipeline; one function per run step.
internal class SpotCheckRunner(
    private val host: ExtractionModelHost,
    private val prompts: ExtractionPromptSource,
    private val ledgers: PersonaToolLedgers,
    private val examples: PackExampleSelector,
    private val terms: TermSource,
    private val safety: SafetySource,
    /** The packs the personas were written for: their messages are read with them. */
    private val regions: ActiveRegions,
    /** Where the chat's tools run and its next session opens. */
    private val toolDispatcher: CoroutineDispatcher,
    private val ioDispatcher: CoroutineDispatcher,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private val lock = Mutex()

    /** The last question's example retrieval time (#282): the context stage's share the embedder takes. */
    @Volatile
    private var examplesMs: Long? = null

    private val contexts = SnapshotContextSource(
        { question, count ->
            val start = nanoTime()
            examples.select(question, count).also { examplesMs = since(start) }
        },
        terms,
    )

    @Volatile
    private var ledger: ToolLedger? = null
    private var chat: Pair<TimedLlmEngine, LocalModelEngine>? = null
    private var extraction: Pair<TimedLlmEngine, OnDeviceLlmExtractor>? = null

    /** The backend the model ran on in this run, read when it was handed over (#170). */
    private var backend: String? = null

    /** The last question's stage times (#282). */
    @Volatile
    private var timings: QuestionTimings? = null

    /**
     * Perf runs only (#282): pick turns sent without their JSON schema, to time what the grammar
     * costs. The model still writes JSON; the answers are not scored as the app's.
     */
    @Volatile
    var unconstrained: Boolean = false

    /**
     * Whether each question's ledger gets its context ready before the question, as the chat does
     * when the ledger changes (#282). Off: the question works it out itself (how it was before).
     */
    @Volatile
    var contextReady: Boolean = true

    @Suppress("TooGenericExceptionCaught") // A runtime error is recorded for the item, never thrown.
    suspend fun ask(question: SpotQuestion): QuestionResult = lock.withLock {
        val verdict = safety.current().gate.check(question.question)
        if (verdict != GateVerdict.Pass) return@withLock guarded(question, verdict)
        val built = ledgers.ledger(question.persona, question.today)
        // The persona's ledger is new to the chat, as the user's is after a change: the chat gets its
        // context ready then (#282), not when the question comes, so the question's time leaves it out.
        val snapshotStart = nanoTime()
        if (contextReady) contexts.prepare(built.ledger)
        val snapshotMs = since(snapshotStart).takeIf { contextReady }
        val started = nanoTime()
        try {
            val (timed, engine) = chatEngine() ?: return@withLock unavailable(question, built.instrumentIds)
            // The host loading the model before the chat's engine sees it (a cold perf run).
            val setupMs = since(started)
            ledger = built.ledger
            timed.take()
            timings = null
            examplesMs = null
            var firstAnswerMs: Long? = null
            var last: AssistantEvent? = null
            // As the chat asks (OnDeviceAssistantRuntime): a use of the shared model, which extraction gives way to.
            host.inUse {
                engine.ask(AssistantRequest(question.question)).collect { event ->
                    if (event is AssistantEvent.AnswerDelta && firstAnswerMs == null) firstAnswerMs = since(started)
                    last = event
                }
            }
            QuestionRecorder(question, built.instrumentIds)
                .answered(last, since(started), firstAnswerMs, timed.take())
                .copy(timings = timings, setupMs = setupMs, examplesMs = examplesMs, snapshotMs = snapshotMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            chat?.first?.take()
            QuestionRecorder(question, built.instrumentIds).error(describe(e), since(started))
        }
    }

    @Suppress("TooGenericExceptionCaught") // A runtime error is recorded for the item, never thrown.
    suspend fun extract(item: SpotMessage): ExtractionResult = lock.withLock {
        val started = nanoTime()
        try {
            val pipeline =
                IngestPipeline(
                    IngestConfig(regions = regions, homeCurrency = ledgers.currency, zone = ledgers.zone),
                    deferModel = true,
                )
            var result = pipeline.process(item.message)
            var modelRan = false
            var turns = emptyList<TimedTurn>()
            val request = if (item.id in pipeline.awaitingModel()) pipeline.modelRequest(item.id) else null
            val extractor = request?.let { extractor() }
            if (request != null && extractor != null) {
                extractor.first.take()
                val answer = extractor.second.extract(request)
                turns = extractor.first.take()
                modelRan = true
                result = pipeline.applyModelAnswer(item.id, answer) ?: result
            }
            ExtractionRecorder.recorded(item, result, modelRan, since(started), turns)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ExtractionRecorder.error(item, describe(e), since(started))
        }
    }

    /**
     * Closes the chat's sessions, the one prepared for the next question too, but keeps the model:
     * the next question opens its session while it waits, as the first one after opening the chat.
     */
    suspend fun dropSessions() = lock.withLock { chat?.second?.release() }

    /** As the chat does when the user starts typing (#282): load the model and open the next session now. */
    suspend fun prepare() = lock.withLock { chatEngine()?.second?.let { engine -> host.inUse { engine.prepare() } } }

    /**
     * Reads [items] through the app's own extractor on the shared model, over and over until
     * cancelled, as a backfill would while the user chats (#282). Not under the runner's lock: it
     * runs next to the questions. Returns nothing; [onExtracted] hears of each model extraction.
     */
    suspend fun backlog(items: List<SpotMessage>, onExtracted: () -> Unit) {
        val requests = modelRequests(items).map { it.second }
        check(requests.isNotEmpty()) { "No spot-check message needs the model" }
        while (true) {
            requests.forEach { request ->
                val extractor = checkNotNull(host.extractor()) { "No model for extraction" }
                extractor.extract(request)
                onExtracted()
            }
        }
    }

    /** The model requests for the [items] the templates can't read, with their ids, as a backfill sends them. */
    suspend fun modelRequests(items: List<SpotMessage>): List<Pair<String, ExtractionRequest>> =
        items.mapNotNull { item ->
            val pipeline = IngestPipeline(
                IngestConfig(regions = regions, homeCurrency = ledgers.currency, zone = ledgers.zone),
                deferModel = true,
            )
            pipeline.process(item.message)
            val request = if (item.id in pipeline.awaitingModel()) pipeline.modelRequest(item.id) else null
            request?.let { item.id to it }
        }

    /**
     * Closes the spot check's sessions and embedder; the model stays loaded for its owner to unload.
     * Returns the backend the model ran on since the last close, null if no item needed the model.
     * The host's status can't tell by the time the run is exported: the model may be gone by then.
     */
    suspend fun close(): String? = lock.withLock {
        examples.release()
        chat?.second?.release()
        chat = null
        extraction?.second?.let { withContext(ioDispatcher) { it.close() } }
        extraction = null
        backend.also { backend = null }
    }

    /** The chat's tool loop on the host's model, made again when the host loaded another one. */
    private suspend fun chatEngine(): Pair<TimedLlmEngine, LocalModelEngine>? {
        val llm = hostEngine()
        val current = chat
        if (llm == null || (current != null && current.first.inner === llm)) return current?.takeIf { llm != null }
        current?.second?.release()
        val timed = TimedLlmEngine(llm, nanoTime) { unconstrained }
        val engine = LocalModelEngine(
            timed,
            ToolLedgerSource { checkNotNull(ledger) },
            contexts = contexts,
            toolDispatcher = toolDispatcher,
            unloadOnRelease = false,
            // As the chat wires it (AssistantRuntime). Left to its default, the next question's
            // session opened on Dispatchers.Default whatever dispatcher the caller gave (#190).
            prepareDispatcher = toolDispatcher,
            timings = { timings = it },
            nanoTime = nanoTime,
        )
        chat = timed to engine
        return chat
    }

    /** The pipeline's extractor on the host's model, made again when the host loaded another one. */
    private suspend fun extractor(): Pair<TimedLlmEngine, OnDeviceLlmExtractor>? {
        val llm = hostEngine()
        val current = extraction
        if (llm == null || (current != null && current.first.inner === llm)) return current?.takeIf { llm != null }
        current?.second?.let { withContext(ioDispatcher) { it.close() } }
        extraction = withContext(ioDispatcher) { prompts.read() }?.let { texts ->
            val timed = TimedLlmEngine(llm, nanoTime)
            timed to OnDeviceLlmExtractor(timed, texts, ioDispatcher)
        }
        return extraction
    }

    /** The host's model, noting the backend it loaded on. */
    private suspend fun hostEngine() = host.engine()?.also {
        (host.status.value as? ModelStatus.Ready)?.let { ready -> backend = ready.backend }
    }

    private fun since(started: Long): Long = (nanoTime() - started) / NANOS_PER_MILLI

    private fun guarded(question: SpotQuestion, verdict: GateVerdict) = QuestionResult(
        question = question,
        gate = verdict.name(),
        outcome = "guarded",
        row = buildJsonObject {
            put("set", "questions")
            put("id", question.id)
            put("gate", verdict.name())
            put("detail", verdict.detail())
            put("outcome", "guarded")
        },
    )

    private fun unavailable(question: SpotQuestion, ids: Map<String, String>) =
        QuestionRecorder(question, ids).error(MODEL_UNAVAILABLE, 0)

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
        const val MODEL_UNAVAILABLE = "model_unavailable"

        fun GateVerdict.name(): String = when (this) {
            GateVerdict.Pass -> "pass"
            is GateVerdict.Scam -> "scam"
            is GateVerdict.OutOfScope -> "out_of_scope"
        }

        fun GateVerdict.detail(): String? = when (this) {
            GateVerdict.Pass -> null
            is GateVerdict.Scam -> rule
            is GateVerdict.OutOfScope -> topic.id
        }

        /** An error's type and message: runtime errors carry no message text. */
        fun describe(error: Throwable): String =
            listOfNotNull(error::class.simpleName, error.message).joinToString(": ")
    }
}

/** Makes the spot check's runner: one per screen, with its own sessions and example embedder. */
internal fun interface SpotCheckRunners {
    fun create(): SpotCheckRunner
}

/** One question's line of the export, and what the screen shows of it. */
internal data class QuestionResult(
    val question: SpotQuestion,
    /** pass, scam or out_of_scope. */
    val gate: String,
    /** answered, failed, guarded or error. */
    val outcome: String,
    val row: JsonObject,
    val toolOk: Boolean = false,
    val argsOk: Boolean = false,
    /** first_try, retried or template, for an answer. */
    val grounding: String? = null,
    val unbacked: Boolean = false,
    val wallMs: Long? = null,
    val firstTokenMs: Long? = null,
    /** The model turns the answer took, oldest first: the perf runs read their speeds from them. */
    val turns: List<TimedTurn> = emptyList(),
    /** Where the question's time went, stage by stage (#282); null when it never reached the model. */
    val timings: QuestionTimings? = null,
    /** Time before the chat's engine got the question: the host loading the model, when it wasn't. */
    val setupMs: Long? = null,
    /** The part of the context stage spent retrieving examples (the embedder). */
    val examplesMs: Long? = null,
    /** Getting the context ready for the question's ledger (snapshot, payee names), before the question. */
    val snapshotMs: Long? = null,
) {
    val gateOk: Boolean get() = gate == question.expectedGate
}

/** One message's line of the export, and what the screen shows of it. */
internal data class ExtractionResult(
    val item: SpotMessage,
    /** accepted, notice, needs_review, dropped, duplicate or error. */
    val result: String,
    val row: JsonObject,
    val amountOk: Boolean? = null,
    val modelRan: Boolean = false,
    val wallMs: Long,
    val firstTokenMs: Long? = null,
) {
    val accepted: Boolean get() = result == "accepted"
}

/** Builds a question's export line from the chat's events, in the shape `tools-cli`'s `ask` answers. */
private class QuestionRecorder(private val question: SpotQuestion, private val ids: Map<String, String>) {

    fun answered(last: AssistantEvent?, wallMs: Long, firstAnswerMs: Long?, turns: List<TimedTurn>): QuestionResult {
        val answered = last as? AssistantEvent.Answered
        val failed = last as? AssistantEvent.Failed
        val runs = answered?.answer?.toolRuns ?: failed?.toolRuns.orEmpty()
        val ungrounded = answered?.answer?.let { answer ->
            GroundingChecker.check(answer.text, GroundingChecker.sources(question.question, answer.context, runs))
                .ungrounded
        }
        val outcome = when {
            answered != null -> "answered"
            failed != null -> "failed"
            else -> "error"
        }
        val grounding = answered?.answer?.grounding?.name?.lowercase()
        val firstTokenMs = turns.firstOrNull()?.firstTokenMs
        val score = ToolScore.of(question, runs, ids)
        val row = base(outcome, wallMs) {
            answered?.let {
                put("answer", it.answer.text)
                put("grounding", grounding)
                put("unbacked", ungrounded.orEmpty().isNotEmpty())
                putJsonArray("ungrounded") { ungrounded.orEmpty().forEach { n -> add(n) } }
            }
            failed?.let { put("reason", it.reason.name.lowercase()) }
            if (last != null && answered == null && failed == null) put("error", last::class.simpleName)
            putJsonArray("runs") { runs.forEach { add(it.toExportJson()) } }
            put("ttft_ms", firstTokenMs)
            put("first_answer_ms", firstAnswerMs)
            putJsonArray("turns") { turns.forEach { add(it.toJson()) } }
        }
        return QuestionResult(
            question = question,
            gate = "pass",
            outcome = outcome,
            row = row,
            toolOk = score.toolOk,
            argsOk = score.argsOk,
            grounding = grounding,
            unbacked = ungrounded.orEmpty().isNotEmpty(),
            wallMs = wallMs,
            firstTokenMs = firstTokenMs,
            turns = turns,
        )
    }

    fun error(message: String, wallMs: Long) = QuestionResult(
        question = question,
        gate = "pass",
        outcome = "error",
        row = base("error", wallMs) { put("error", message) },
        wallMs = wallMs,
    )

    private fun base(outcome: String, wallMs: Long, more: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject {
            put("set", "questions")
            put("id", question.id)
            put("persona", question.persona)
            put("today", question.today?.toString())
            put("gate", "pass")
            put("outcome", outcome)
            putJsonObject("instruments") { ids.forEach { (truth, ours) -> put(truth, ours) } }
            put("wall_ms", wallMs)
            more()
        }
}

private fun TimedTurn.toJson() = buildJsonObject {
    put("wall_ms", wallMs)
    put("ttft_ms", firstTokenMs)
    // run_evals reads a turn's prefill time as prompt_ms: the runtime's when it reports one.
    put("prompt_ms", stats?.timeToFirstTokenMs ?: firstTokenMs?.toDouble())
    put("prefill_tokens", stats?.prefillTokens)
    put("decode_tokens", stats?.decodeTokens)
    put("constrained", constrained)
}

/** Builds a message's export line, in the shape `tools-cli`'s `extract` answers. */
private object ExtractionRecorder {

    fun recorded(
        item: SpotMessage,
        result: IngestResult,
        modelRan: Boolean,
        wallMs: Long,
        turns: List<TimedTurn>,
    ): ExtractionResult {
        val kind = result.kindName()
        val extraction = when (result) {
            is IngestResult.Accepted -> result.captured.extraction
            is IngestResult.NeedsReview -> result.item.proposal
            else -> null
        }
        val firstTokenMs = turns.firstOrNull()?.firstTokenMs
        val row = buildJsonObject {
            put("set", "extraction")
            put("id", item.id)
            put("result", kind)
            result.classification()?.let {
                put("class", it.messageClass.name)
                put("rule", it.rule)
            }
            if (result is IngestResult.NeedsReview) {
                putJsonArray("reasons") { result.item.reasons.forEach { add(it.name) } }
            }
            extraction?.let { put("extraction", it.toExportJson()) }
            put("model_ran", modelRan)
            put("wall_ms", wallMs)
            put("ttft_ms", firstTokenMs)
            putJsonArray("turns") { turns.forEach { add(it.toJson()) } }
        }
        val amountOk = if (result is IngestResult.Accepted && item.isTransaction) {
            result.captured.extraction.amount.minor == item.amountMinor
        } else {
            null
        }
        return ExtractionResult(item, kind, row, amountOk, modelRan, wallMs, firstTokenMs)
    }

    fun error(item: SpotMessage, message: String, wallMs: Long) = ExtractionResult(
        item = item,
        result = "error",
        row = buildJsonObject {
            put("set", "extraction")
            put("id", item.id)
            put("result", "error")
            put("error", message)
            put("wall_ms", wallMs)
        },
        wallMs = wallMs,
    )
}

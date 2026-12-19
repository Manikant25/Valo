package com.manikant.valo.feature.debug.impl.playground

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.ingest.templates.TemplateParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Clock
import kotlin.time.Instant

/** A message to extract from: one the pipeline saw, or text pasted in. */
internal data class MessageChoice(
    val id: String,
    val sender: String,
    val body: String,
    val origin: MessageOrigin?,
    val receivedAt: Instant,
    val sourceType: SourceType,
)

internal enum class ExtractSource { Messages, Paste }

/** Times for one extraction; wall-clock from the call to `generate`. */
internal data class ExtractTiming(
    val timeToFirstTokenMs: Long?,
    val totalMs: Long,
    val backend: String,
    /** This run opened the extraction session, so it includes reading the system prompt. */
    val readSystemPrompt: Boolean,
)

internal data class ExtractUiState(
    val source: ExtractSource = ExtractSource.Messages,
    val filter: String = "",
    /** The messages matching [filter], newest first, at most [MAX_CHOICES]. */
    val choices: List<MessageChoice> = emptyList(),
    val totalMessages: Int = 0,
    /** The loaded generator persona, whose messages have truth; null for real capture. */
    val persona: String? = null,
    val selected: MessageChoice? = null,
    val pasted: String = "",
    val running: Boolean = false,
    /** The model's reply so far, streamed. */
    val raw: String = "",
    val comparison: ExtractionComparison? = null,
    val timing: ExtractTiming? = null,
    val error: String? = null,
    val notLoaded: Boolean = false,
    val engine: EngineState = EngineState.Unloaded,
) {
    companion object {
        const val MAX_CHOICES = 50
    }
}

/**
 * Runs the S1 extraction prompt (grammar-constrained to its JSON Schema) on one message and puts
 * the model's fields next to the template parser's and, for a generator message, the truth. The
 * result is shown only: nothing goes to the ledger, and nothing is logged.
 */
internal class ExtractViewModel(
    private val repository: PipelineRepository,
    private val fixtures: FixtureFiles,
    private val engine: PlaygroundEngine,
    private val assets: PlaygroundAssets,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: Clock = Clock.System,
    private val nanoTime: () -> Long = System::nanoTime,
) : ViewModel() {

    private val local = MutableStateFlow(ExtractUiState())

    val uiState: StateFlow<ExtractUiState> = combine(local, repository.state, engine.state) { state, pipeline, eng ->
        val filtered = pipeline.messages.asSequence()
            .filter { it.matches(state.filter) }
            .distinctBy { it.message.id }
            .take(ExtractUiState.MAX_CHOICES)
            .map { it.choice() }
            .toList()
        state.copy(
            choices = filtered,
            totalMessages = pipeline.messages.size,
            persona = pipeline.fixture?.persona,
            engine = eng,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, local.value)

    private val sessionLock = Mutex()
    private var parent: LlmSession? = null
    private var parentEngine: LlmEngine? = null
    private var prompts: PlaygroundPrompts? = null
    private var truthPersona: String? = null
    private var truth: Map<String, JsonObject> = emptyMap()

    fun setSource(source: ExtractSource) = local.update { it.copy(source = source) }

    fun setFilter(text: String) = local.update { it.copy(filter = text) }

    fun select(choice: MessageChoice) = local.update { it.copy(selected = choice) }

    fun setPasted(text: String) = local.update { it.copy(pasted = text) }

    fun run() {
        val model = engine.state.value as? EngineState.Loaded
        val message = target()
        when {
            local.value.running || message == null -> Unit

            model == null -> local.update { it.copy(notLoaded = true) }

            else -> {
                local.update {
                    it.copy(running = true, raw = "", comparison = null, timing = null, error = null, notLoaded = false)
                }
                viewModelScope.launch { extract(message, model) }
            }
        }
    }

    override fun onCleared() {
        engine.closeLater(listOfNotNull(parent))
    }

    private fun target(): RawMessage? {
        val state = local.value
        return when (state.source) {
            ExtractSource.Messages -> state.selected?.let {
                RawMessage(it.id, it.sourceType, it.sender, it.body, it.receivedAt)
            }

            ExtractSource.Paste -> state.pasted.trim().takeIf { it.isNotEmpty() }?.let {
                RawMessage(PASTED_ID, SourceType.SHARE, PASTED_SENDER, it, clock.now())
            }
        }
    }

    @Suppress("TooGenericExceptionCaught") // Any runtime error is shown, never thrown.
    private suspend fun extract(message: RawMessage, model: EngineState.Loaded) {
        val receivedOn = message.receivedAt.toLocalDateTime(ZONE).date
        try {
            val texts = prompts ?: withContext(ioDispatcher) { PlaygroundPrompts.read(assets) }.also { prompts = it }
            val (base, readPrompt) = sessionLock.withLock { parentOn(model.engine, texts) }
            val options = GenerationOptions(maxOutputTokens = MAX_OUTPUT_TOKENS, jsonSchema = texts.extractionSchema)
            val started = nanoTime()
            var firstToken: Long? = null
            sessionLock.withLock { base.fork() }.use { fork ->
                fork.generate(extractionTurn(message), options).collect { token ->
                    if (firstToken == null) firstToken = nanoTime()
                    local.update { it.copy(raw = it.raw + token.text) }
                }
            }
            val ended = nanoTime()
            val comparison = ExtractionComparison.compare(
                raw = local.value.raw,
                message = message,
                receivedOn = receivedOn,
                // The packs the session read its messages with.
                template = TemplateParser(repository.state.value.regions).parse(message, receivedOn),
                truth = truthFor(message),
            )
            val timing = ExtractTiming(
                timeToFirstTokenMs = firstToken?.let { (it - started) / NANOS_PER_MILLI },
                totalMs = (ended - started) / NANOS_PER_MILLI,
                backend = model.model.report.backend,
                readSystemPrompt = readPrompt,
            )
            local.update { it.copy(running = false, comparison = comparison, timing = timing) }
        } catch (e: CancellationException) {
            local.update { it.copy(running = false) }
            throw e
        } catch (e: Exception) {
            local.update { it.copy(running = false, error = describe(e)) }
        }
    }

    /** The parent session with the extraction prompt read in, opened again when the engine changed. */
    private suspend fun parentOn(engine: LlmEngine, texts: PlaygroundPrompts): Pair<LlmSession, Boolean> {
        val current = parent
        if (current != null && parentEngine === engine && current.isUsable) return current to false
        current?.let { withContext(ioDispatcher) { it.close() } }
        val opened = engine.openSession(
            SessionOptions(systemPrompt = texts.extractionSystem, prefillSystemPrompt = true, constrainedOutput = true),
        )
        parent = opened
        parentEngine = engine
        return opened to true
    }

    /** The generator's truth for a persona message, from the persona's `messages.jsonl`. */
    private suspend fun truthFor(message: RawMessage): JsonObject? {
        val persona = repository.state.value.fixture?.persona ?: return null
        if (truthPersona != persona) {
            truth = withContext(ioDispatcher) { readTruth(persona) }
            truthPersona = persona
        }
        return truth[message.id]
    }

    private fun readTruth(persona: String): Map<String, JsonObject> {
        val text = fixtures.read("$persona/messages.jsonl") ?: return emptyMap()
        return text.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
            val row = json.parseToJsonElement(line).jsonObject
            val id = row["id"]?.jsonPrimitive?.content
            val truth = row["truth"] as? JsonObject
            if (id != null && truth != null) id to truth else null
        }.toMap()
    }

    private companion object {
        /** What the S1 bench gave one constrained extraction (18/18 parsed on the Fold4). */
        const val MAX_OUTPUT_TOKENS = 160
        const val NANOS_PER_MILLI = 1_000_000L
        const val PASTED_ID = "pasted"
        const val PASTED_SENDER = "(pasted)"
        val ZONE = TimeZone.of("Asia/Kolkata")
        val json = Json { ignoreUnknownKeys = true }
    }
}

private fun MessageTrace.matches(filter: String): Boolean {
    val query = filter.trim()
    return query.isEmpty() || message.body.contains(query, ignoreCase = true) ||
        message.sender.contains(query, ignoreCase = true)
}

private fun MessageTrace.choice() = MessageChoice(
    id = message.id,
    sender = message.sender,
    body = message.body,
    origin = origin,
    receivedAt = message.receivedAt,
    sourceType = message.sourceType,
)

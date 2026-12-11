package com.manikant.valo.feature.debug.impl.playground

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.llm.GenerationOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class TurnStatus { Streaming, Done, Stopped, Failed }

/**
 * What one turn cost. Times are wall-clock from the call to `generate`; the runtime's own numbers
 * are added when it reports them.
 */
internal data class TurnMetrics(
    val timeToFirstTokenMs: Long?,
    val totalMs: Long,
    /** Decode speed: the runtime's when it reports one, else streamed chunks over the decode time. */
    val tokensPerSecond: Double?,
    val decodeTokens: Int?,
    /** `LlmSession.tokenCount()` after the turn: system prompt, every turn and every reply so far. */
    val contextTokens: Int?,
    val backend: String?,
    /** This turn opened a new parent session, so its first-token time includes reading the system prompt. */
    val readSystemPrompt: Boolean,
)

internal data class ChatTurn(
    val id: Int,
    val question: String,
    val answer: String = "",
    val status: TurnStatus = TurnStatus.Streaming,
    val metrics: TurnMetrics? = null,
    val error: String? = null,
    /** The tool call S1 expects, for a seed question. */
    val expected: String? = null,
)

internal enum class ChatNotice {
    /** Send was tapped with no model loaded. */
    NotLoaded,

    /** A stop ended the conversation's session; the next question runs on a fresh fork of the system prompt. */
    Reforked,
}

internal data class ChatUiState(
    val systemPrompt: String = "",
    val toolsPreset: String = "",
    val seeds: List<SeedQuestion> = emptyList(),
    val input: String = "",
    val turns: List<ChatTurn> = emptyList(),
    val notice: ChatNotice? = null,
    val engine: EngineState = EngineState.Unloaded,
) {
    val generating: Boolean get() = turns.lastOrNull()?.status == TurnStatus.Streaming
    val loaded: Boolean get() = engine is EngineState.Loaded
}

/**
 * Free chat with the model, following `LlmSession`'s pattern: one parent session holds the system
 * prompt (read once), the conversation runs on a fork of it, and a stopped turn's fork is closed
 * and replaced by a new fork of the parent. Nothing here logs the questions or the answers.
 */
internal class ChatViewModel(
    private val engine: PlaygroundEngine,
    private val assets: PlaygroundAssets,
    private val ioDispatcher: CoroutineDispatcher,
    private val nanoTime: () -> Long = System::nanoTime,
) : ViewModel() {

    private val local = MutableStateFlow(ChatUiState())

    val uiState: StateFlow<ChatUiState> = combine(local, engine.state) { state, engineState ->
        state.copy(engine = engineState)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, local.value)

    private val sessions = ChatSessions(ioDispatcher)

    private var turn: Job? = null
    private var nextId = 0

    init {
        viewModelScope.launch {
            val prompts = withContext(ioDispatcher) { PlaygroundPrompts.read(assets) }
            local.update { it.copy(toolsPreset = prompts.toolsSystem, seeds = prompts.seeds) }
        }
    }

    fun setSystemPrompt(text: String) = local.update { it.copy(systemPrompt = text) }

    fun useToolsPreset() = local.update { it.copy(systemPrompt = it.toolsPreset) }

    fun setInput(text: String) = local.update { it.copy(input = text) }

    fun ask(seed: SeedQuestion) = send(seed.question, seed.expected)

    fun send() {
        val question = local.value.input.trim()
        if (question.isNotEmpty()) send(question, expected = null)
    }

    /** Stops the running turn, then replaces its (now unusable) fork with a new fork of the parent. */
    fun stop() {
        val running = turn ?: return
        viewModelScope.launch {
            running.cancelAndJoin()
            if (sessions.replaceCancelled()) local.update { it.copy(notice = ChatNotice.Reforked) }
        }
    }

    /** Starts a new conversation on the same system prompt. */
    fun newChat() {
        if (local.value.generating) return
        viewModelScope.launch {
            sessions.reset()
            local.update { it.copy(turns = emptyList(), notice = null) }
        }
    }

    override fun onCleared() {
        engine.closeLater(sessions.open)
    }

    private fun send(question: String, expected: String?) {
        if (local.value.generating) return
        val model = engine.state.value as? EngineState.Loaded
        if (model == null) {
            local.update { it.copy(notice = ChatNotice.NotLoaded) }
            return
        }
        val id = nextId++
        local.update {
            it.copy(input = "", notice = null, turns = it.turns + ChatTurn(id, question, expected = expected))
        }
        turn = viewModelScope.launch { run(id, question, model) }
    }

    @Suppress("TooGenericExceptionCaught") // Any runtime error is shown on the turn, never thrown.
    private suspend fun run(id: Int, question: String, model: EngineState.Loaded) {
        val started = nanoTime()
        var firstToken: Long? = null
        var chunks = 0
        try {
            val (session, readPrompt) = sessions.conversation(model.engine, local.value.systemPrompt)
            val generateStarted = nanoTime()
            session.generate(question, GenerationOptions(maxOutputTokens = MAX_OUTPUT_TOKENS)).collect { token ->
                if (firstToken == null) firstToken = nanoTime()
                chunks++
                updateTurn(id) { it.copy(answer = it.answer + token.text) }
            }
            val ended = nanoTime()
            val stats = session.lastStats()
            val contextTokens = sessions.tokenCount(session)
            val metrics = TurnMetrics(
                timeToFirstTokenMs = firstToken?.let { (it - generateStarted) / NANOS_PER_MILLI },
                totalMs = (ended - started) / NANOS_PER_MILLI,
                tokensPerSecond = stats?.decodeTokensPerSecond ?: chunkRate(chunks, firstToken, ended),
                decodeTokens = stats?.decodeTokens,
                contextTokens = contextTokens,
                backend = model.model.report.backend,
                readSystemPrompt = readPrompt,
            )
            updateTurn(id) { it.copy(status = TurnStatus.Done, metrics = metrics) }
        } catch (e: CancellationException) {
            updateTurn(id) { it.copy(status = TurnStatus.Stopped) }
            throw e
        } catch (e: Exception) {
            updateTurn(id) { it.copy(status = TurnStatus.Failed, error = describe(e)) }
        }
    }

    private fun updateTurn(id: Int, change: (ChatTurn) -> ChatTurn) = local.update { state ->
        state.copy(turns = state.turns.map { if (it.id == id) change(it) else it })
    }

    private companion object {
        /** Enough for a few paragraphs; the context holds 4,000 tokens in all. */
        const val MAX_OUTPUT_TOKENS = 512
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

/** Streamed chunks per second after the first, when the runtime reports no decode speed. */
private fun chunkRate(chunks: Int, firstToken: Long?, ended: Long): Double? {
    val start = firstToken ?: return null
    val seconds = (ended - start).toDouble() / NANOS_PER_SECOND
    return if (chunks > 1 && seconds > 0) (chunks - 1) / seconds else null
}

private const val NANOS_PER_SECOND = 1_000_000_000.0

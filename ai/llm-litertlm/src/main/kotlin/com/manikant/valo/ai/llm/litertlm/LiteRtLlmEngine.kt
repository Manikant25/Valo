package com.manikant.valo.ai.llm.litertlm

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.Sampling
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.Token
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Which processor runs the model. GPU needs the GPU build of a model (e.g. `*-gpu.litertlm`). */
enum class LiteRtBackend { Cpu, Gpu }

/**
 * @property modelPath absolute path of a `.litertlm` file.
 * @property maxNumTokens KV-cache size (prompt + output); null keeps the model's default.
 * @property cacheDir where LiteRT-LM may cache compiled GPU programs and weights between loads.
 * @property collectStats turn on LiteRT-LM's benchmark counters so [LlmSession.lastStats] works.
 */
data class LiteRtLlmConfig(
    val modelPath: String,
    val backend: LiteRtBackend = LiteRtBackend.Cpu,
    val maxNumTokens: Int? = null,
    val cacheDir: String? = null,
    val cpuThreads: Int? = null,
    val collectStats: Boolean = false,
)

/** [LlmEngine] on Google's LiteRT-LM runtime (`com.google.ai.edge.litertlm`). */
class LiteRtLlmEngine(private val config: LiteRtLlmConfig) : LlmEngine {

    private val lock = Mutex()

    @Volatile
    private var engine: Engine? = null

    override val capabilities = LlmCapabilities(
        constrainedJson = true,
        forkReusesCache = true,
        reportsStats = config.collectStats,
    )

    override val isLoaded: Boolean get() = engine != null

    override suspend fun load() = lock.withLock {
        if (engine != null) return@withLock
        engine = withContext(Dispatchers.IO) { initializeEngine(config.toEngineConfig(), config.collectStats) }
    }

    override suspend fun unload() = lock.withLock {
        val current = engine ?: return@withLock
        engine = null
        withContext(Dispatchers.IO) { current.close() }
    }

    override fun close() = runBlocking { unload() }

    override suspend fun openSession(options: SessionOptions): LlmSession {
        val loaded = checkNotNull(engine) { "Model not loaded; call load() first" }
        val conversation = withContext(Dispatchers.IO) {
            loaded.createConversation(options.toConversationConfig())
        }
        return LiteRtSession(conversation, options, config.collectStats)
    }

    private fun LiteRtLlmConfig.toEngineConfig() = EngineConfig(
        modelPath = modelPath,
        backend = when (backend) {
            LiteRtBackend.Cpu -> Backend.CPU(threadCount = cpuThreads)
            LiteRtBackend.Gpu -> Backend.GPU()
        },
        maxNumTokens = maxNumTokens,
        cacheDir = cacheDir,
    )

    private fun SessionOptions.toConversationConfig() = ConversationConfig(
        systemInstruction = systemPrompt?.let { Contents.of(it) },
        samplerConfig = sampling.toSamplerConfig(),
        automaticToolCalling = false,
        prefillPrefaceOnInit = prefillSystemPrompt,
        // Valo's prompts ask for short answers; thinking tokens would only add latency.
        thinkingConfig = ThinkingConfig(enableThinking = false),
        enableResponseFormat = constrainedOutput,
    )

    private fun Sampling.toSamplerConfig() =
        SamplerConfig(topK = topK, topP = topP, temperature = temperature, seed = seed)
}

/** Guards [ExperimentalFlags], which are process-wide and read when an [Engine] initializes. */
private val experimentalFlagsLock = Any()

/**
 * Creates and initializes an [Engine]. If [Engine.initialize] throws, the engine is closed (when
 * it got as far as holding native memory) before the error is rethrown. `enableBenchmark` is set
 * only for this engine's initialization and restored afterwards, so it doesn't leak to engines
 * created later in the process.
 */
@OptIn(ExperimentalApi::class)
internal fun initializeEngine(config: EngineConfig, collectStats: Boolean): Engine =
    synchronized(experimentalFlagsLock) {
        val previous = ExperimentalFlags.enableBenchmark
        ExperimentalFlags.enableBenchmark = collectStats
        try {
            val engine = Engine(config)
            runCatching { engine.initialize() }
                .onFailure { error ->
                    // In 0.20.1 a failed initialize() holds no native handle, and close() would throw.
                    if (engine.isInitialized()) runCatching { engine.close() }.onFailure(error::addSuppressed)
                }
                .getOrThrow()
            engine
        } finally {
            ExperimentalFlags.enableBenchmark = previous
        }
    }

private class LiteRtSession(
    private val conversation: Conversation,
    private val options: SessionOptions,
    private val collectStats: Boolean,
) : LlmSession {

    override fun generate(prompt: String, options: GenerationOptions): Flow<Token> {
        check(options.jsonSchema == null || this.options.constrainedOutput) {
            "jsonSchema needs a session opened with SessionOptions(constrainedOutput = true)"
        }
        return conversation.sendMessageAsync(
            prompt,
            maxOutputToken = options.maxOutputTokens,
            responseFormat = options.jsonSchema?.let { ResponseFormat.json(it) },
        )
            .map { Token(it.text()) }
            .filter { it.text.isNotEmpty() }
            // LiteRT-LM's flow doesn't stop decoding when its collector goes away.
            .onCompletion { cause -> if (cause is CancellationException) conversation.cancelProcess() }
            .flowOn(Dispatchers.IO)
    }

    override fun fork(): LlmSession = LiteRtSession(conversation.clone(), options, collectStats)

    @OptIn(ExperimentalApi::class)
    override fun lastStats(): GenerationStats? {
        // Throws when the engine was created without the benchmark flag.
        val info = if (collectStats) runCatching { conversation.getBenchmarkInfo() }.getOrNull() else null
        return info?.let {
            GenerationStats(
                prefillTokens = it.lastPrefillTokenCount,
                decodeTokens = it.lastDecodeTokenCount,
                timeToFirstTokenMs = it.timeToFirstTokenInSecond * MS_PER_SECOND,
                prefillTokensPerSecond = it.lastPrefillTokensPerSecond,
                decodeTokensPerSecond = it.lastDecodeTokensPerSecond,
            )
        }
    }

    override fun close() = conversation.close()

    private fun Message.text(): String =
        contents.contents.filterIsInstance<Content.Text>().joinToString(separator = "") { it.text }

    private companion object {
        const val MS_PER_SECOND = 1000.0
    }
}

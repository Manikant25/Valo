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
import java.io.File
import java.io.FileNotFoundException

/** Which processor runs the model. */
enum class LiteRtBackend { Cpu, Gpu }

/**
 * @property modelPath absolute path of a `.litertlm` file, loaded on every backend that has no
 *   entry in [modelPaths].
 * @property backends the order to try backends in; [LiteRtLlmEngine.load] uses the first one that
 *   initializes. The last one is always tried, so make it the safest (CPU).
 * @property modelPaths a different file per backend, e.g. the `-gpu.litertlm` build for GPU.
 *   TODO(#72, #18): Gallery's catalogue runs the plain `gemma-4-E2B-it.litertlm` on GPU. If the
 *   Fold4 confirms it, drop the GPU-only file (and its entry here) and ship one file per model.
 * @property modelVersion names the model build for the remembered backend choice, so a new build
 *   gets every backend tried again. Pass the catalogue's version or commit hash; the default (the
 *   file name) misses a file replaced in place.
 * @property maxNumTokens KV-cache size (prompt + output); null keeps the model's default.
 * @property cacheDir where LiteRT-LM may cache compiled GPU programs and weights between loads.
 * @property collectStats turn on LiteRT-LM's benchmark counters so [LlmSession.lastStats] works.
 */
data class LiteRtLlmConfig(
    val modelPath: String,
    val backends: List<LiteRtBackend> = listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu),
    val modelPaths: Map<LiteRtBackend, String> = emptyMap(),
    val modelVersion: String = File(modelPath).name,
    val maxNumTokens: Int? = null,
    val cacheDir: String? = null,
    val cpuThreads: Int? = null,
    val collectStats: Boolean = false,
) {
    init {
        require(backends.isNotEmpty()) { "backends must not be empty" }
        require(backends.distinct().size == backends.size) { "backends must not repeat" }
    }

    /** The model file to load on [backend]. */
    fun modelPathFor(backend: LiteRtBackend): String = modelPaths[backend] ?: modelPath
}

/**
 * [LlmEngine] on Google's LiteRT-LM runtime (`com.google.ai.edge.litertlm`).
 *
 * [load] tries [LiteRtLlmConfig.backends] in order and remembers the outcome in [backendStore] per
 * device and model version, so a backend that failed, or crashed the process during init, is
 * skipped from then on. The app passes a [SharedPreferencesBackendStore]; the default forgets
 * everything when the process ends.
 */
class LiteRtLlmEngine(
    private val config: LiteRtLlmConfig,
    private val backendStore: BackendStore = InMemoryBackendStore(),
) : LlmEngine {

    private val lock = Mutex()

    @Volatile
    private var engine: Engine? = null

    /** The backend the model is loaded on and how it was picked; null while not loaded. */
    @Volatile
    var backendChoice: BackendChoice? = null
        private set

    override val capabilities = LlmCapabilities(
        constrainedJson = true,
        forkReusesCache = true,
        reportsStats = config.collectStats,
    )

    override val isLoaded: Boolean get() = engine != null

    /**
     * Loads the model on the first of [LiteRtLlmConfig.backends] that initializes; see
     * [backendChoice] for which one and why. Throws [NoBackendLoadedException] if none does.
     */
    override suspend fun load() = lock.withLock {
        if (engine != null) return@withLock
        val (loaded, choice) = withContext(Dispatchers.IO) {
            val candidates = config.backends.map { BackendFallback.Candidate(it, config.modelPathFor(it)) }
            BackendFallback(backendStore, config.modelVersion).load(candidates) { candidate ->
                if (!File(candidate.modelPath).isFile) throw FileNotFoundException(candidate.modelPath)
                initializeEngine(config.toEngineConfig(candidate), config.collectStats)
            }
        }
        engine = loaded
        backendChoice = choice
    }

    override suspend fun unload() = lock.withLock {
        val current = engine ?: return@withLock
        engine = null
        backendChoice = null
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

    private fun LiteRtLlmConfig.toEngineConfig(candidate: BackendFallback.Candidate) = EngineConfig(
        modelPath = candidate.modelPath,
        backend = when (candidate.backend) {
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

    override suspend fun fork(): LlmSession =
        LiteRtSession(withContext(Dispatchers.IO) { conversation.clone() }, options, collectStats)

    override suspend fun tokenCount(): Int = withContext(Dispatchers.IO) { conversation.getTokenCount() }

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

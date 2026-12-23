package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.InMemoryVerifiedModelStore
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.ModelFileVerifier
import com.manikant.valo.ai.llm.ModelIntegrity
import com.manikant.valo.ai.llm.ModelIntegrityException
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.VerifiedModelStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Which processor runs the model. [Npu] needs a model file compiled for the phone's NPU and the
 * vendor's dispatch library; neither exists for the Fold4's SM8475, so there it fails to load. It
 * is never in the app's default order, only asked for by the debug perf runs (#41).
 */
enum class LiteRtBackend { Cpu, Gpu, Npu }

/**
 * @property modelPath absolute path of a `.litertlm` file, loaded on every backend that has no
 *   entry in [modelPaths]. One file serves both backends: on the Fold4 the plain
 *   `gemma-4-E2B-it.litertlm` loads and runs on GPU as well as CPU (#72, #18). Don't use the
 *   GPU-only `gemma-4-E2B-it-gpu.litertlm` build from the same Hugging Face repo: with it every
 *   constrained JSON reply starts with a duplicated `{"`, so none of them parse (0/18 in #18).
 * @property backends the order to try backends in; [LiteRtLlmEngine.load] uses the first one that
 *   initializes. The last one is always tried, so make it the safest (CPU).
 * @property modelPaths a different file for a backend, in place of [modelPath] there. Empty by
 *   default, which is what the app ships; the bench uses it to give GPU a broken file.
 * @property modelIntegrity the size and SHA-256 [modelPath] must have, from the model catalogue.
 *   [LiteRtLlmEngine.load] checks it before any native call and throws [ModelIntegrityException]
 *   if it doesn't match: a file that isn't a model can abort a debuggable process inside GPU init
 *   (#72). Files in [modelPaths] are not checked. Null: no check.
 * @property modelVersion names the model build for the remembered backend choice, so a new build
 *   gets every backend tried again. Pass the catalogue's version or commit hash; the default (the
 *   file name) misses a file replaced in place.
 * @property maxNumTokens KV-cache size: the most tokens a session holds (system prompt, turns and
 *   replies). Always set, because it sizes the cache and so peak RAM; left to the model file, it
 *   could be the full context window. 4,000 is what Gallery's catalogue gives Gemma 4 E2B.
 * @property cacheDir where LiteRT-LM may cache compiled GPU programs and weights between loads; use
 *   [liteRtCacheDir] (under `noBackupFilesDir`, which the system does not clear). Null: no cache.
 * @property collectStats turn on LiteRT-LM's benchmark counters so [LlmSession.lastStats] works.
 * @property speculativeDecoding use Gemma 4's multi-token prediction (MTP) when the model loads on
 *   GPU and the file says it supports it (`ModelInfo.hasSpeculativeDecodingSupport()`). On the
 *   Fold4 it about doubles GPU decode speed (22.5 against 12 tok/s on the 4th fork; #18, #79).
 *   Never on CPU, also after a GPU→CPU fallback: in LiteRT-LM 0.20.1 a CPU turn with it fails
 *   after several forks (#72). On by default; the runtime's own default is off.
 * @property cancelTimeoutMillis how long a cancel or close waits for the runtime to confirm that a
 *   turn has stopped before going ahead anyway.
 * @property nativeLibraryDir where the NPU backend looks for the vendor's dispatch library: the
 *   app's `ApplicationInfo.nativeLibraryDir`. Only read for [LiteRtBackend.Npu]; null: the runtime's default.
 */
data class LiteRtLlmConfig(
    val modelPath: String,
    val backends: List<LiteRtBackend> = listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu),
    val modelPaths: Map<LiteRtBackend, String> = emptyMap(),
    val modelIntegrity: ModelIntegrity? = null,
    val modelVersion: String = File(modelPath).name,
    val maxNumTokens: Int = DEFAULT_MAX_NUM_TOKENS,
    val cacheDir: String? = null,
    val cpuThreads: Int? = null,
    val collectStats: Boolean = false,
    val speculativeDecoding: Boolean = true,
    val cancelTimeoutMillis: Long = DEFAULT_CANCEL_TIMEOUT_MILLIS,
    val nativeLibraryDir: String? = null,
) {
    init {
        require(backends.isNotEmpty()) { "backends must not be empty" }
        require(backends.distinct().size == backends.size) { "backends must not repeat" }
        require(maxNumTokens > 0) { "maxNumTokens must be positive" }
        require(cancelTimeoutMillis > 0) { "cancelTimeoutMillis must be positive" }
    }

    /** The model file to load on [backend]. */
    fun modelPathFor(backend: LiteRtBackend): String = modelPaths[backend] ?: modelPath

    /**
     * Whether speculative decoding (MTP) runs when the model is loaded on [backend]: asked for, on
     * GPU, and [modelSupportsIt] (read only when the first two hold, as it opens the model file).
     */
    fun speculativeDecodingOn(backend: LiteRtBackend, modelSupportsIt: () -> Boolean = { true }): Boolean =
        speculativeDecoding && backend == LiteRtBackend.Gpu && modelSupportsIt()

    companion object {
        /** The KV-cache size for Gemma 4 E2B. */
        const val DEFAULT_MAX_NUM_TOKENS = 4_000
        private const val DEFAULT_CANCEL_TIMEOUT_MILLIS = 10_000L
    }
}

/**
 * [LlmEngine] on Google's LiteRT-LM runtime (`com.google.ai.edge.litertlm`).
 *
 * [load] tries [LiteRtLlmConfig.backends] in order and remembers the outcome in [backendStore] per
 * device and model version, so a backend that failed, or crashed the process during init, is
 * skipped from then on. The app passes a [SharedPreferencesBackendStore]; the default forgets
 * everything when the process ends.
 *
 * With [LiteRtLlmConfig.modelIntegrity] set, [load] first checks the model file's size and
 * SHA-256, and remembers a match in [verifiedModels] by the file's size and modification time, so
 * a warm load doesn't hash the file again. The app passes a [SharedPreferencesVerifiedModelStore];
 * the default forgets when the process ends.
 *
 * [unload] cancels running turns and closes every open session before it closes the engine, and
 * waits for closes already in progress on other threads, so no conversation outlives the engine
 * it runs on (#162). Unloading twice, or closing after an unload, does nothing. Native init and
 * close, and the file check, run on [ioDispatcher].
 */
class LiteRtLlmEngine internal constructor(
    private val config: LiteRtLlmConfig,
    private val backendStore: BackendStore,
    private val ioDispatcher: CoroutineDispatcher,
    private val nativeEngines: NativeEngineFactory,
    verifiedModels: VerifiedModelStore = InMemoryVerifiedModelStore(),
) : LlmEngine {

    constructor(
        config: LiteRtLlmConfig,
        backendStore: BackendStore = InMemoryBackendStore(),
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        verifiedModels: VerifiedModelStore = InMemoryVerifiedModelStore(),
    ) : this(config, backendStore, ioDispatcher, LiteRtNativeEngineFactory(config), verifiedModels)

    private val verifier = ModelFileVerifier(verifiedModels, ioDispatcher)

    private class Loaded(val engine: NativeEngine, val sessions: OpenSessions, val choice: BackendChoice)

    private val lock = Mutex()

    @Volatile
    private var loaded: Loaded? = null

    /** The backend the model is loaded on and how it was picked; null while not loaded. */
    val backendChoice: BackendChoice? get() = loaded?.choice

    /** Sessions opened (or forked) and not yet closed. */
    internal val openSessionCount: Int get() = loaded?.sessions?.size ?: 0

    override val capabilities = LlmCapabilities(
        constrainedJson = true,
        forkReusesCache = true,
        reportsStats = config.collectStats,
    )

    override val isLoaded: Boolean get() = loaded != null

    /**
     * Loads the model on the first of [LiteRtLlmConfig.backends] that initializes; see
     * [backendChoice] for which one and why. Throws [ModelIntegrityException] before any native
     * call if the model file doesn't match [LiteRtLlmConfig.modelIntegrity] (nothing is
     * remembered against a backend), and [NoBackendLoadedException] if no backend loads.
     */
    override suspend fun load() = lock.withLock {
        if (loaded != null) return@withLock
        val candidates = config.backends.map { BackendFallback.Candidate(it, config.modelPathFor(it)) }
        verifyModelFile(candidates)
        val (engine, choice) = withContext(ioDispatcher) {
            BackendFallback(backendStore, config.modelVersion).load(candidates, nativeEngines::create)
        }
        loaded = Loaded(engine, OpenSessions(ioDispatcher, config.cancelTimeoutMillis), choice)
    }

    /**
     * Checks [LiteRtLlmConfig.modelPath] when a backend will load it. A missing file is left to the
     * fallback, which reports it as [BackendAttempt.Outcome.ModelMissing].
     */
    private suspend fun verifyModelFile(candidates: List<BackendFallback.Candidate>) {
        val expected = config.modelIntegrity ?: return
        if (candidates.none { it.modelPath == config.modelPath }) return
        val file = File(config.modelPath)
        if (withContext(ioDispatcher) { file.isFile }) verifier.verify(file, expected)
    }

    override suspend fun unload() = lock.withLock {
        val current = loaded ?: return@withLock
        loaded = null
        withContext(ioDispatcher) {
            current.sessions.closeAll().forEach { it.shutdown() }
            current.engine.close()
        }
    }

    override fun close() = runBlocking { unload() }

    override suspend fun openSession(options: SessionOptions): LlmSession = lock.withLock {
        // Under the lock, so an unload can't close the engine while the conversation is created.
        val current = checkNotNull(loaded) { "Model not loaded; call load() first" }
        withContext(ioDispatcher) { current.sessions.adopt(current.engine.createConversation(options), options) }
    }
}

package com.manikant.valo.spikes.llmbench

import android.content.Context
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.litertlm.BackendAttempt
import com.manikant.valo.ai.llm.litertlm.BackendStore
import com.manikant.valo.ai.llm.litertlm.InMemoryBackendStore
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmEngine
import com.manikant.valo.ai.llm.litertlm.SharedPreferencesBackendStore
import com.manikant.valo.ai.llm.litertlm.liteRtCacheDir
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.random.Random

@Serializable
data class ChoiceCheck(val loadMs: Double, val choice: ChoiceReport)

/** GPU given a model file it can't run, CPU the real one: does the engine fall back, and remember? */
@Serializable
data class FallbackCase(
    val name: String,
    val gpuModelFile: String,
    val loadMs: Double,
    val choice: ChoiceReport?,
    val fellBackToCpu: Boolean,
    /** What the GPU attempt reported (the thrown error's text, or the missing file). */
    val gpuAttempt: AttemptReport?,
    /** The record read back from [SharedPreferencesBackendStore] after the load. */
    val storeAfter: RecordReport?,
    val gpuRememberedAsFailed: Boolean,
    /** A second load with the same store: GPU should be skipped if it was remembered. */
    val secondLoad: ChoiceReport?,
    val error: String?,
)

/** Speculative decoding asked for: what the engine turned on, and turns across forks. */
@Serializable
data class MtpCase(val name: String, val choice: ChoiceReport?, val turns: List<TurnMeasure>, val errors: List<String>)

@Serializable
data class EngineChecksResult(
    val checks: List<String>,
    val choice: ChoiceCheck? = null,
    val fallback: List<FallbackCase>? = null,
    val cancel: List<CancelBackendCheck>? = null,
    val tokens: List<TokenBackendCheck>? = null,
    val mtp: List<MtpCase>? = null,
    val crashArm: CrashArmResult? = null,
    val crashVerify: CrashVerifyResult? = null,
    /** A check that threw as a whole; the others still ran. */
    val errors: List<String> = emptyList(),
)

/**
 * Model files, stores and engine configs shared by the engine checks. [modelFile] is the plain
 * Gemma file, which runs on both backends.
 */
class EngineCheckEnv(val context: Context, val assets: BenchAssets, val modelFile: File, val log: (String) -> Unit) {
    val workDir = File(context.filesDir, "engine-checks").apply { mkdirs() }

    /**
     * A file the size of a small model that isn't one, in plain text. Its bytes stay valid UTF-8:
     * LiteRT-LM 0.20.1 quotes the file's header in its error, and under CheckJNI (debuggable
     * builds) a non-UTF-8 message aborts the process (see [garbageModel]).
     */
    val corruptModel: File by lazy {
        File(workDir, "not-a-model.litertlm").apply {
            if (length() != CORRUPT_BYTES) {
                val line = "This is not a LiteRT-LM model.\n".toByteArray()
                writeBytes(ByteArray(CORRUPT_BYTES.toInt()) { line[it % line.size] })
            }
        }
    }

    /**
     * Random bytes. The runtime's error quotes the first bytes ("Invalid magic number or failed
     * to read: …"), and on a debuggable build CheckJNI aborts the process in `nativeCreateEngine`
     * when it throws a message that isn't valid UTF-8: a real native crash for the crash marker.
     */
    val garbageModel: File by lazy {
        File(workDir, "garbage.litertlm").apply {
            if (length() != CORRUPT_BYTES) writeBytes(Random(CORRUPT_SEED).nextBytes(CORRUPT_BYTES.toInt()))
        }
    }

    /** A valid `.litertlm` that holds an embedding model, not an LLM. */
    val embeddingModel = File(modelFile.parentFile, EMBEDDING_MODEL)

    val missingModel = File(workDir, "missing.litertlm")

    /** A store in SharedPreferences, as the app uses, kept apart from the app's own file. */
    fun preferencesStore(): BackendStore =
        SharedPreferencesBackendStore(context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE))

    fun config(
        backends: List<LiteRtBackend>,
        modelPaths: Map<LiteRtBackend, String> = emptyMap(),
        modelVersion: String = modelFile.name,
        speculativeDecoding: Boolean = false,
        cacheDir: File = liteRtCacheDir(context),
    ) = LiteRtLlmConfig(
        modelPath = modelFile.absolutePath,
        // Only the plain file is checked: the broken files in modelPaths still reach the runtime.
        modelIntegrity = KnownModels.integrityOf(modelFile),
        backends = backends,
        modelPaths = modelPaths,
        modelVersion = modelVersion,
        maxNumTokens = MAX_NUM_TOKENS,
        cacheDir = cacheDir.absolutePath,
        collectStats = true,
        speculativeDecoding = speculativeDecoding,
    )

    fun engine(config: LiteRtLlmConfig, store: BackendStore = InMemoryBackendStore()) =
        LiteRtLlmEngine(config, store, verifiedModels = KnownModels.verifiedStore(context))

    private companion object {
        const val EMBEDDING_MODEL = "embeddinggemma-2-text-270m.litertlm"
        const val PREFERENCES = "engine_checks_backends"
        const val CORRUPT_BYTES = 4L * 1024 * 1024
        const val CORRUPT_SEED = 72
        const val MAX_NUM_TOKENS = 4096
    }
}

/**
 * The `engine` suite: checks of the hardened LiteRT-LM engine (#72, #77) that need the phone.
 * - [EngineCheck.Choice]: GPU then CPU on the plain file; which loads, and how long it takes.
 * - [EngineCheck.Fallback]: GPU given a corrupt file, an embedding model or no file; CPU the real
 *   one. Did it fall back, what did GPU throw, and did the store remember GPU as failed?
 * - [EngineCheck.Cancel]: cancel after 5 and 20 chunks, 10 times each, per backend (see [CancelCheck]).
 * - [EngineCheck.Tokens]: `tokenCount()` against the runtime's counts (see [TokenCountCheck]).
 * - [EngineCheck.Mtp]: speculative decoding asked for, after a GPU→CPU fallback and on GPU.
 * - [EngineCheck.CrashArm] or [EngineCheck.CrashArmAbort], then [EngineCheck.CrashVerify]: the crash
 *   marker, over two launches (see
 *   [CrashMarkerCheck]).
 */
class EngineChecks(private val env: EngineCheckEnv, private val memory: MemoryProbe) {

    /**
     * Runs [checks] in a fixed order. [writeNow] saves a result before the process is killed on
     * purpose (the crash-marker check).
     */
    suspend fun run(checks: Set<EngineCheck>, writeNow: (EngineChecksResult) -> Unit): EngineChecksResult {
        var result = EngineChecksResult(checks = checks.map { it.id })
        val errors = mutableListOf<String>()
        suspend fun step(check: EngineCheck, block: suspend (EngineChecksResult) -> EngineChecksResult) {
            if (check !in checks) return
            env.log("== ${check.id}")
            result = runCatching { block(result) }.getOrElse {
                errors += "${check.id}: ${it.stackTraceToString()}"
                env.log("${check.id} failed: $it")
                result
            }
            memory.snapshot("after_${check.id}")
        }
        step(EngineCheck.Choice) { it.copy(choice = choice()) }
        step(EngineCheck.Fallback) { it.copy(fallback = fallback()) }
        step(EngineCheck.Cancel) { it.copy(cancel = CancelCheck(env).run()) }
        step(EngineCheck.Tokens) { it.copy(tokens = TokenCountCheck(env).run()) }
        step(EngineCheck.Mtp) { it.copy(mtp = mtp()) }
        step(EngineCheck.CrashArm) { CrashMarkerCheck(env).arm { arm -> writeNow(it.copy(crashArm = arm)) } }
        step(EngineCheck.CrashArmAbort) { it.copy(crashArm = CrashMarkerCheck(env).armAbort()) }
        step(EngineCheck.CrashVerify) { it.copy(crashVerify = CrashMarkerCheck(env).verify()) }
        return result.copy(errors = errors)
    }

    private suspend fun choice(): ChoiceCheck {
        val config = env.config(listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu))
        val engine = env.engine(config)
        val loadMs = timeMs { engine.load() }
        val choice = ChoiceReport.from(checkNotNull(engine.backendChoice), config)
        env.log("choice: ${choice.backend} in ${loadMs.toInt()} ms, attempts ${choice.attempts}")
        engine.unload()
        return ChoiceCheck(loadMs, choice)
    }

    private suspend fun fallback(): List<FallbackCase> = listOf(
        "corrupt-file" to env.corruptModel,
        "embedding-model" to env.embeddingModel,
        "missing-file" to env.missingModel,
    ).map { (name, gpuFile) -> fallbackCase(name, gpuFile) }

    private suspend fun fallbackCase(name: String, gpuFile: File): FallbackCase {
        val version = "fallback-$name"
        val store = env.preferencesStore().apply { clear(version) }
        val config = env.config(
            backends = listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu),
            modelPaths = mapOf(LiteRtBackend.Gpu to gpuFile.absolutePath),
            modelVersion = version,
        )
        var loadMs = 0.0
        val first = runCatching {
            val engine = env.engine(config, store)
            loadMs = timeMs { engine.load() }
            ChoiceReport.from(checkNotNull(engine.backendChoice), config).also { engine.unload() }
        }
        val storeAfter = RecordReport.from(store.read(version))
        val second = if (first.isSuccess) {
            runCatching {
                val engine = env.engine(config, store)
                engine.load()
                ChoiceReport.from(checkNotNull(engine.backendChoice), config).also { engine.unload() }
            }.getOrNull()
        } else {
            null
        }
        store.clear(version)
        val choice = first.getOrNull()
        val case = FallbackCase(
            name = name,
            gpuModelFile = gpuFile.name,
            loadMs = loadMs,
            choice = choice,
            fellBackToCpu = choice?.backend == LiteRtBackend.Cpu.label,
            gpuAttempt = choice?.attempts?.firstOrNull { it.backend == LiteRtBackend.Gpu.label },
            storeAfter = storeAfter,
            gpuRememberedAsFailed = storeAfter?.failed.orEmpty().contains(LiteRtBackend.Gpu.label),
            secondLoad = second,
            error = first.exceptionOrNull()?.toString(),
        )
        env.log("fallback $name: ${case.choice?.backend}, GPU ${case.gpuAttempt}, store $storeAfter")
        return case
    }

    private suspend fun mtp(): List<MtpCase> = listOf(
        mtpCase("gpu-fails-to-cpu", mapOf(LiteRtBackend.Gpu to env.corruptModel.absolutePath)),
        mtpCase("gpu", emptyMap()),
    )

    /**
     * The llm suite's sequence that failed on CPU with speculative decoding on (#18): a prefilled
     * system prompt, three questions on forks, then a 256-token answer on a fourth fork.
     */
    private suspend fun mtpCase(name: String, modelPaths: Map<LiteRtBackend, String>): MtpCase {
        val config = env.config(
            backends = listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu),
            modelPaths = modelPaths,
            speculativeDecoding = true,
        )
        val engine = env.engine(config)
        engine.load()
        val choice = ChoiceReport.from(checkNotNull(engine.backendChoice), config)
        val turns = mutableListOf<TurnMeasure>()
        val errors = mutableListOf<String>()
        engine.openSession(SessionOptions(systemPrompt = env.assets.assistantSystemPrompt, prefillSystemPrompt = true))
            .use { base ->
                env.assets.questions.take(MTP_QUESTIONS).forEachIndexed { i, question ->
                    turns += forkTurn(base, "question_$i", question, LlmBench.toolCall, errors)
                }
                turns += forkTurn(base, "decode", env.assets.decodePrompt, LlmBench.longAnswer, errors)
            }
        engine.unload()
        env.log("mtp $name: ${choice.backend} speculative=${choice.speculativeDecoding} errors=$errors")
        return MtpCase(name, choice, turns, errors)
    }

    private suspend fun forkTurn(
        base: LlmSession,
        label: String,
        prompt: String,
        options: GenerationOptions,
        errors: MutableList<String>,
    ): TurnMeasure = runCatching { base.fork().use { measureTurn(label, it, prompt, options) } }
        .getOrElse { error ->
            errors += "$label: $error"
            failedTurn(label, error)
        }

    private companion object {
        const val MTP_QUESTIONS = 3
    }
}

/** A turn that threw, recorded with its error in place of the output. */
fun failedTurn(label: String, error: Throwable) = TurnMeasure(
    label = label, ttftMs = 0.0, totalMs = 0.0, chunks = 0, decodeTokensPerSecond = 0.0,
    runtimePrefillTokens = null, runtimeDecodeTokens = null, runtimeTtftMs = null,
    runtimePrefillTokensPerSecond = null, runtimeDecodeTokensPerSecond = null,
    output = "ERROR: ${error.javaClass.simpleName}: ${error.message}",
)

/** True if [this] choice skipped GPU because of an earlier crash or failure. */
val ChoiceReport.skippedGpu: Boolean
    get() = attempts.any {
        it.backend == LiteRtBackend.Gpu.label &&
            it.outcome in setOf(BackendAttempt.Outcome.CrashedBefore.name, BackendAttempt.Outcome.FailedBefore.name)
    }

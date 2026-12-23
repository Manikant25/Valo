package com.manikant.valo.spikes.llmbench

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import com.manikant.valo.ai.llm.litertlm.LiteRtEmbedder
import com.manikant.valo.ai.llm.litertlm.LiteRtEmbedderConfig
import com.manikant.valo.ai.llm.litertlm.liteRtCacheDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Everything one run writes: what ran, where, and the suite's result or the error. */
@Serializable
data class RunEnvelope(
    val suite: String,
    val run: Int,
    val backend: String,
    val model: String,
    val modelBytes: Long,
    val runtime: String,
    val device: DeviceInfo,
    val startedAtMs: Long,
    /** "on", "off" or "default" (the runtime decides). */
    val speculativeDecoding: String = "default",
    /** True when the runtime's cache dir was emptied before this run (a cold load). */
    val cacheCleared: Boolean = false,
    /** Bytes in the runtime's cache dir before loading: 0 means nothing was cached. */
    val cacheBytesBefore: Long = 0,
    val modelInfo: ModelInfoReport? = null,
    /** The model file's size and SHA-256 check before the run; null for a file the bench doesn't know. */
    val modelCheck: ModelCheckReport? = null,
    val load: LoadRunResult? = null,
    val decode: DecodeRunResult? = null,
    val llm: LlmRunResult? = null,
    val battery: BatteryRunResult? = null,
    val embed: EmbedRunResult? = null,
    val engine: EngineChecksResult? = null,
    val memory: MemoryReport? = null,
    val error: String? = null,
)

/**
 * Runs one benchmark suite in a fresh process and writes `files/results/<out>`. Started by
 * `scripts/run_bench.sh` with `adb shell am start`; models are read from `files/models/` (pushed
 * with adb, never bundled). Extras: `suite` (llm, battery, embed, load for load time only,
 * decode for decode speed only, engine for the engine checks, or init to only create the model
 * folder before the first push), `model`, `backend` (cpu, gpu), `run`, `out`, `spec` (on:
 * speculative decoding, which the engine runs on GPU only; off or default: the runtime's
 * default, off), `check` (the engine checks to run, see [EngineCheck]), `freshCache` (empty the
 * runtime's cache dir first, for a cold load) and `delayS` (seconds to wait before starting, e.g.
 * to unplug for a battery run).
 */
class BenchActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status = TextView(this)
        setContentView(ScrollView(this).apply { addView(status) })
        if (savedInstanceState == null) start()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun start() {
        val request = RunRequest.from(intent, DEFAULT_MODEL)
        // The app must create its model folder itself: files that adb pushes into a folder the
        // shell user created are not readable by the app.
        val modelDir = File(getExternalFilesDir(null), "models").apply { mkdirs() }
        val modelFile = File(modelDir, request.modelName)
        if (request.suite == "init") {
            log("BENCH_READY $modelDir")
            return
        }
        log("$request")

        scope.launch {
            if (request.delaySeconds > 0) {
                log("starting in ${request.delaySeconds} s")
                delay(request.delaySeconds * MS_PER_SECOND)
            }
            if (request.freshCache) cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            val memory = MemoryProbe(scope).also { it.start() }
            val envelope = envelope(request, modelFile)
            val result = try {
                runCatching {
                    check(modelFile.isFile) { "Model not found: $modelFile" }
                    // Before the suite, so its load times don't include hashing the file: the
                    // engines then find it verified (unchanged size and modification time).
                    val checked = envelope.copy(modelCheck = KnownModels.check(this@BenchActivity, modelFile))
                    runSuite(checked, modelFile, request, memory) { early ->
                        write(request.out, checked.copy(engine = early, memory = memory.stop()))
                    }
                }.getOrElse { envelope.copy(error = it.stackTraceToString()) }
            } finally {
                RuntimeKnobs.reset()
            }
            write(request.out, result.copy(memory = memory.stop()))
        }
    }

    private fun envelope(request: RunRequest, modelFile: File) = RunEnvelope(
        suite = request.suite,
        run = request.run,
        backend = request.backend.name.lowercase(),
        model = request.modelName,
        modelBytes = modelFile.length(),
        runtime = RUNTIME,
        device = DeviceInfo.read(this),
        startedAtMs = System.currentTimeMillis(),
        speculativeDecoding = request.speculativeLabel,
        cacheCleared = request.freshCache,
        cacheBytesBefore = cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() },
        modelInfo = if (modelFile.isFile) RuntimeKnobs.modelInfo(modelFile.absolutePath) else null,
    )

    private suspend fun runSuite(
        envelope: RunEnvelope,
        modelFile: File,
        request: RunRequest,
        memory: MemoryProbe,
        writeNow: (EngineChecksResult) -> Unit,
    ): RunEnvelope {
        val assets = BenchAssets(this)
        val backend = request.backend
        // The engine turns speculative decoding on for GPU only; on CPU "on" is ignored.
        val speculative = request.speculativeDecoding == true
        fun engine() = LlmBench.engineFor(this, modelFile, backend, speculativeDecoding = speculative)
        return when (envelope.suite) {
            "load" -> envelope.copy(load = LoadBench(memory, ::log).run(engine()))

            "decode" -> envelope.copy(decode = DecodeBench(assets, memory, ::log).run(engine()))

            "llm" -> envelope.copy(llm = LlmBench(assets, memory, ::log).run(engine()))

            "battery" -> envelope.copy(
                battery = BatteryBench(this, assets, memory, ::log).run(engine()),
            )

            "engine" -> {
                val env = EngineCheckEnv(this, assets, modelFile, ::log)
                envelope.copy(engine = EngineChecks(env, memory).run(EngineCheck.parse(request.checks), writeNow))
            }

            "embed" -> {
                val config = LiteRtEmbedderConfig(
                    modelPath = modelFile.absolutePath,
                    backend = backend,
                    cacheDir = liteRtCacheDir(this@BenchActivity).absolutePath,
                )
                envelope.copy(embed = EmbedBench(memory, ::log).run(LiteRtEmbedder(config), config.batchSize))
            }

            else -> error("Unknown suite ${envelope.suite}")
        }
    }

    private fun write(name: String, envelope: RunEnvelope) {
        val dir = File(getExternalFilesDir(null), "results").apply { mkdirs() }
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(json.encodeToString(RunEnvelope.serializer(), envelope))
        tmp.renameTo(File(dir, name))
        log("BENCH_DONE $name error=${envelope.error != null}")
    }

    // Bench progress for the host script (file names, timings, synthetic prompts), never user data.
    @SuppressLint("ValoLogPrivateData")
    private fun log(message: String) {
        Log.i(TAG, message)
        runOnUiThread { status.append(message + "\n") }
    }

    private companion object {
        const val TAG = "LlmBench"
        const val DEFAULT_MODEL = "gemma-4-E2B-it.litertlm"
        const val RUNTIME = "com.google.ai.edge.litertlm:litertlm-android:0.20.1"
        const val MS_PER_SECOND = 1000L
        val json = Json {
            prettyPrint = true
            encodeDefaults = true
        }
    }
}

package com.manikant.valo.spikes.llmbench

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtEmbedder
import com.manikant.valo.ai.llm.litertlm.LiteRtEmbedderConfig
import com.manikant.valo.ai.llm.litertlm.liteRtCacheDir
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
    val llm: LlmRunResult? = null,
    val battery: BatteryRunResult? = null,
    val embed: EmbedRunResult? = null,
    val memory: MemoryReport? = null,
    val error: String? = null,
)

/**
 * Runs one benchmark suite in a fresh process and writes `files/results/<out>`. Started by
 * `scripts/run_bench.sh` with `adb shell am start`; models are read from `files/models/` (pushed
 * with adb, never bundled). Extras: `suite` (llm, battery, embed, or init to only create the
 * model folder before the first push), `model`, `backend` (cpu, gpu), `run`, `out`.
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
        val suite = intent.getStringExtra("suite") ?: "llm"
        val modelName = intent.getStringExtra("model") ?: DEFAULT_MODEL
        val backend = if (intent.getStringExtra("backend") == "gpu") LiteRtBackend.Gpu else LiteRtBackend.Cpu
        val run = intent.getIntExtra("run", 1)
        val out = intent.getStringExtra("out") ?: "$suite-${backend.name.lowercase()}-run$run.json"
        // The app must create its model folder itself: files that adb pushes into a folder the
        // shell user created are not readable by the app.
        val modelDir = File(getExternalFilesDir(null), "models").apply { mkdirs() }
        val modelFile = File(modelDir, modelName)
        if (suite == "init") {
            log("BENCH_READY $modelDir")
            return
        }
        log("suite=$suite model=$modelName backend=$backend run=$run")

        scope.launch {
            val memory = MemoryProbe(scope).also { it.start() }
            val envelope = RunEnvelope(
                suite = suite,
                run = run,
                backend = backend.name.lowercase(),
                model = modelName,
                modelBytes = modelFile.length(),
                runtime = RUNTIME,
                device = DeviceInfo.read(this@BenchActivity),
                startedAtMs = System.currentTimeMillis(),
            )
            val result = runCatching {
                check(modelFile.isFile) { "Model not found: $modelFile" }
                runSuite(envelope, modelFile, backend, memory)
            }.getOrElse { envelope.copy(error = it.stackTraceToString()) }
            write(out, result.copy(memory = memory.stop()))
        }
    }

    private suspend fun runSuite(
        envelope: RunEnvelope,
        modelFile: File,
        backend: LiteRtBackend,
        memory: MemoryProbe,
    ): RunEnvelope {
        val assets = BenchAssets(this)
        return when (envelope.suite) {
            "llm" -> envelope.copy(llm = LlmBench(assets, memory, ::log).run(engine(modelFile, backend)))

            "battery" -> envelope.copy(
                battery = BatteryBench(this, assets, memory, ::log).run(engine(modelFile, backend)),
            )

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

    private fun engine(modelFile: File, backend: LiteRtBackend) = LlmBench.engineFor(this, modelFile, backend)

    private fun write(name: String, envelope: RunEnvelope) {
        val dir = File(getExternalFilesDir(null), "results").apply { mkdirs() }
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(json.encodeToString(RunEnvelope.serializer(), envelope))
        tmp.renameTo(File(dir, name))
        log("BENCH_DONE $name error=${envelope.error != null}")
    }

    private fun log(message: String) {
        Log.i(TAG, message)
        runOnUiThread { status.append(message + "\n") }
    }

    private companion object {
        const val TAG = "LlmBench"
        const val DEFAULT_MODEL = "gemma-4-E2B-it.litertlm"
        const val RUNTIME = "com.google.ai.edge.litertlm:litertlm-android:0.20.1"
        val json = Json {
            prettyPrint = true
            encodeDefaults = true
        }
    }
}

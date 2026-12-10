package com.manikant.valo.spikes.llmbench

import android.os.Process
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class CrashArmResult(
    /** "kill" (the process kills itself during GPU init) or "abort" (GPU init aborts it). */
    val mode: String,
    val modelVersion: String,
    /** The record in SharedPreferences while GPU init was running: `loading` should be gpu. */
    val markerBeforeKill: RecordReport?,
    val msFromMarkerToKill: Double?,
    /** True would mean GPU init had already finished, so the kill missed it: run again. */
    val loadFinishedBeforeKill: Boolean,
    /** "abort" only: the process survived GPU init (it threw instead), and this is what loaded. */
    val survivedChoice: ChoiceReport? = null,
)

@Serializable
data class CrashVerifyResult(
    val modelVersion: String,
    /** What the killed launch left behind. */
    val storeBefore: RecordReport?,
    val loadMs: Double,
    val choice: ChoiceReport?,
    val storeAfter: RecordReport?,
    val gpuSkippedAsCrashed: Boolean,
    val usedCpu: Boolean,
    val error: String?,
)

/**
 * The crash marker over two launches, with the app's [com.manikant.valo.ai.llm.litertlm.SharedPreferencesBackendStore]:
 * 1. [arm] loads GPU then CPU and, once the engine has written its "loading gpu" marker, kills the
 *    process from another coroutine while GPU init is running, as a GPU driver crash would. It
 *    saves its result first. Or [armAbort]: GPU init on a file of random bytes, which aborts the
 *    process inside the runtime on a debuggable build (no result file; the host sees a crash).
 * 2. [verify], in the next launch, reads the marker, loads again (GPU should be skipped as
 *    CrashedBefore and CPU used), then clears the record and the check's own GPU cache.
 *
 * The check uses its own GPU cache folder, so a cache file cut off by the kill can't affect the
 * other suites.
 */
class CrashMarkerCheck(private val env: EngineCheckEnv) {

    private val cacheDir = File(env.workDir, "crash-cache").apply { mkdirs() }

    private fun config() = env.config(
        backends = listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu),
        modelVersion = MODEL_VERSION,
        cacheDir = cacheDir,
    )

    /** Never returns normally: the process is killed. [save] gets the result just before. */
    suspend fun arm(save: (CrashArmResult) -> Unit): Nothing = coroutineScope {
        val store = env.preferencesStore().apply { clear(MODEL_VERSION) }
        val watch = MarkerWatchStore(store, LiteRtBackend.Gpu)
        val engine = env.engine(config(), watch)
        val load = launch { engine.load() }
        withTimeout(MARKER_TIMEOUT_MS) { watch.markerWritten.await() }
        val waited = timeMs { delay(KILL_DELAY_MS) }
        val result = CrashArmResult(
            mode = "kill",
            modelVersion = MODEL_VERSION,
            // Read back through a new store, so this is what SharedPreferences holds, not the watch's copy.
            markerBeforeKill = RecordReport.from(env.preferencesStore().read(MODEL_VERSION)),
            msFromMarkerToKill = waited,
            loadFinishedBeforeKill = load.isCompleted,
        )
        save(result)
        env.log("BENCH_KILL marker=${result.markerBeforeKill} loadFinished=${result.loadFinishedBeforeKill}")
        Process.killProcess(Process.myPid())
        error("unreachable: the process was killed")
    }

    /**
     * Loads GPU (on [EngineCheckEnv.garbageModel]) then CPU. On the Fold4's debug build the GPU
     * init aborts the process, leaving the marker; returns only if it threw instead.
     */
    suspend fun armAbort(): CrashArmResult {
        val store = env.preferencesStore().apply { clear(MODEL_VERSION) }
        val config = config().copy(modelPaths = mapOf(LiteRtBackend.Gpu to env.garbageModel.absolutePath))
        val engine = env.engine(config, store)
        env.log("BENCH_ABORT_EXPECTED loading GPU on ${env.garbageModel.name}")
        engine.load()
        val choice = ChoiceReport.from(checkNotNull(engine.backendChoice), config)
        engine.unload()
        return CrashArmResult(
            mode = "abort",
            modelVersion = MODEL_VERSION,
            markerBeforeKill = null,
            msFromMarkerToKill = null,
            loadFinishedBeforeKill = true,
            survivedChoice = choice,
        ).also { store.clear(MODEL_VERSION) }
    }

    suspend fun verify(): CrashVerifyResult {
        val store = env.preferencesStore()
        val before = RecordReport.from(store.read(MODEL_VERSION))
        val config = config()
        val engine = env.engine(config, store)
        var loadMs = 0.0
        val choice = runCatching {
            loadMs = timeMs { engine.load() }
            ChoiceReport.from(checkNotNull(engine.backendChoice), config).also { engine.unload() }
        }
        val after = RecordReport.from(store.read(MODEL_VERSION))
        store.clear(MODEL_VERSION)
        cacheDir.deleteRecursively()
        val report = choice.getOrNull()
        return CrashVerifyResult(
            modelVersion = MODEL_VERSION,
            storeBefore = before,
            loadMs = loadMs,
            choice = report,
            storeAfter = after,
            gpuSkippedAsCrashed = report?.attempts?.firstOrNull()?.let {
                it.backend == LiteRtBackend.Gpu.label && it.outcome == "CrashedBefore"
            } == true,
            usedCpu = report?.backend == LiteRtBackend.Cpu.label,
            error = choice.exceptionOrNull()?.toString(),
        ).also { env.log("crash verify: $it") }
    }

    private companion object {
        const val MODEL_VERSION = "crash-marker"
        const val MARKER_TIMEOUT_MS = 30_000L

        /** GPU init of the plain file takes 3–10 s on the Fold4 (#18); this lands well inside it. */
        const val KILL_DELAY_MS = 500L
    }
}

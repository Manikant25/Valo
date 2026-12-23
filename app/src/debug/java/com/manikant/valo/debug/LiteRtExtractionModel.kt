package com.manikant.valo.debug

import android.content.Context
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig
import com.manikant.valo.ai.llm.litertlm.liteRtCacheDir
import com.manikant.valo.ai.llm.litertlm.process.MessengerLlmTransport
import com.manikant.valo.ai.llm.litertlm.process.toParams
import com.manikant.valo.ai.llm.remote.LlmLoadException
import com.manikant.valo.ai.llm.remote.RemoteError
import com.manikant.valo.ai.llm.remote.RemoteLlmEngine
import com.manikant.valo.core.data.llm.ExtractionModel
import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.LoadedExtractionModel
import com.manikant.valo.core.data.llm.ModelAvailability
import com.manikant.valo.core.data.llm.ModelUnavailableException
import com.manikant.valo.feature.debug.impl.perf.ModelOverride
import com.manikant.valo.feature.debug.impl.perf.PerfModelOverride
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The pipeline's extraction model: Gemma 4 E2B on LiteRT-LM (Gate G1, #19), GPU with multi-token
 * prediction and CPU as the fallback. The same file and stores as the playground's
 * ([LiteRtPlaygroundRuntime]): pushed with adb into the app's external files dir, verified once
 * by size and SHA-256, and a backend that failed (or crashed the process) on this phone skipped.
 *
 * It runs in the `:llm` process ([com.manikant.valo.ai.llm.litertlm.process.LlmProcessService]),
 * so a native crash or an out-of-memory kill there leaves the app in lite mode instead of ending
 * it. One [RemoteLlmEngine] for the app's life: it counts the process's deaths, so a model that
 * keeps crashing isn't started again until the user retries ([resetFailures]).
 *
 * The #41 perf runs may load another file, backend or MTP setting ([apply]) and then put the
 * app's own setup back. The runtime's counters are on only for them.
 */
internal class LiteRtExtractionModel(private val context: Context) :
    ExtractionModel,
    PerfModelOverride {

    private val modelsDir: File by lazy {
        File(context.getExternalFilesDir(null) ?: context.filesDir, LiteRtPlaygroundRuntime.MODELS_DIR)
    }

    private val integrity = LiteRtPlaygroundRuntime.GEMMA_4_E2B

    @Volatile
    private var override: ModelOverride? = null

    private val modelFile: File get() = File(modelsDir, modelFileName())

    /** Another file than the app's isn't the catalogue's: no SHA-256 check, and its own version. */
    private val ownModel: Boolean get() = modelFileName() == LiteRtPlaygroundRuntime.MODEL_FILE

    override val version: String
        get() = override?.let { "perf/" + modelFileName() + "/" + it.backends.orEmpty().joinToString("+") }
            ?: integrity.sha256

    @Volatile
    private var engine: RemoteLlmEngine? = null

    override fun modelFileName(): String = override?.modelFile ?: LiteRtPlaygroundRuntime.MODEL_FILE

    /** From the next load on; the host has unloaded the model before. */
    override fun apply(override: ModelOverride?) {
        this.override = override
        engine = null
    }

    override fun availability(): ModelAvailability =
        if (modelFile.isFile) ModelAvailability.Present else ModelAvailability.Missing(modelFile.absolutePath)

    override suspend fun load(): LoadedExtractionModel {
        val engine = engine()
        try {
            engine.load()
        } catch (e: LlmLoadException) {
            throw ModelUnavailableException(reason(e), e)
        }
        return LoadedExtractionModel(engine, checkNotNull(engine.backend) { "Loaded without a backend" })
    }

    override fun resetFailures() {
        engine?.resetRestarts()
    }

    private suspend fun engine(): RemoteLlmEngine = engine ?: run {
        val perf = override
        val backends = perf?.backends?.map(::backend) ?: listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu)
        val file = modelFile
        val config = LiteRtLlmConfig(
            modelPath = file.absolutePath,
            backends = backends,
            modelIntegrity = integrity.takeIf { ownModel },
            modelVersion = if (ownModel) integrity.sha256 else file.name + ":" + file.length(),
            cacheDir = withContext(Dispatchers.IO) { liteRtCacheDir(context).absolutePath },
            collectStats = perf?.collectStats ?: false,
            speculativeDecoding = perf?.speculativeDecoding ?: true,
            nativeLibraryDir = context.applicationInfo.nativeLibraryDir.takeIf { LiteRtBackend.Npu in backends },
        )
        RemoteLlmEngine(
            MessengerLlmTransport(context),
            LlmCapabilities(constrainedJson = true, forkReusesCache = true, reportsStats = config.collectStats),
            config.toParams(),
        ).also { engine = it }
    }

    private fun backend(name: String): LiteRtBackend = when (name.lowercase()) {
        "cpu" -> LiteRtBackend.Cpu
        "gpu" -> LiteRtBackend.Gpu
        "npu" -> LiteRtBackend.Npu
        else -> throw IllegalArgumentException("Unknown backend $name")
    }

    private fun reason(error: LlmLoadException): LiteReason = when (error.error) {
        RemoteError.MODEL_MISSING -> LiteReason.Missing(modelFile.absolutePath)
        RemoteError.MODEL_UNVERIFIED -> LiteReason.Unverified(error.message.orEmpty())
        else -> LiteReason.LoadFailed(error.message.orEmpty())
    }
}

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
import com.manikant.valo.ai.modelstore.ModelStorage
import com.manikant.valo.ai.modelstore.ModelStore
import com.manikant.valo.core.data.llm.ExtractionModel
import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.LoadedExtractionModel
import com.manikant.valo.core.data.llm.ModelAvailability
import com.manikant.valo.core.data.llm.ModelUnavailableException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Release builds' extraction model: the catalogue's Gemma 4 E2B that Settings → Valo's brain (or
 * onboarding) downloaded into `filesDir/models/` ([ModelStore]), on LiteRT-LM in the `:llm`
 * process, GPU with multi-token prediction and CPU as the fallback. Off in Valo Lite (a phone below
 * the memory gate, or the user's choice). The runtime checks the file's size and SHA-256 again
 * before loading it; a file that fails is deleted, so Valo's brain shows it as not downloaded.
 */
internal class DownloadedExtractionModel(private val context: Context, private val store: ModelStore) :
    ExtractionModel {

    private val integrity = store.model.integrity

    private val expectedFile: File get() = File(ModelStorage.modelsDir(context), store.model.fileName)

    @Volatile
    private var engine: RemoteLlmEngine? = null

    override val version: String = integrity.sha256

    override fun availability(): ModelAvailability = when {
        store.liteCause() != null -> ModelAvailability.Off
        store.readyFile() != null -> ModelAvailability.Present
        else -> ModelAvailability.Missing(expectedFile.absolutePath)
    }

    override suspend fun load(): LoadedExtractionModel {
        val engine = engine()
        try {
            engine.load()
        } catch (e: LlmLoadException) {
            if (e.error == RemoteError.MODEL_UNVERIFIED) withContext(Dispatchers.IO) { store.delete() }
            throw ModelUnavailableException(reason(e), e)
        }
        return LoadedExtractionModel(engine, checkNotNull(engine.backend) { "Loaded without a backend" })
    }

    override fun resetFailures() {
        engine?.resetRestarts()
    }

    private suspend fun engine(): RemoteLlmEngine = engine ?: run {
        val backends = listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu)
        val config = LiteRtLlmConfig(
            modelPath = expectedFile.absolutePath,
            backends = backends,
            modelIntegrity = integrity,
            modelVersion = integrity.sha256,
            cacheDir = withContext(Dispatchers.IO) { liteRtCacheDir(context).absolutePath },
            collectStats = false,
            speculativeDecoding = true,
        )
        RemoteLlmEngine(
            MessengerLlmTransport(context),
            LlmCapabilities(constrainedJson = true, forkReusesCache = true, reportsStats = false),
            config.toParams(),
        ).also { engine = it }
    }

    private fun reason(error: LlmLoadException): LiteReason = when (error.error) {
        RemoteError.MODEL_MISSING -> LiteReason.Missing(expectedFile.absolutePath)
        RemoteError.MODEL_UNVERIFIED -> LiteReason.Unverified(error.message.orEmpty())
        else -> LiteReason.LoadFailed(error.message.orEmpty())
    }
}

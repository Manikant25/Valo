package com.manikant.valo.debug

import android.content.Context
import com.manikant.valo.ai.llm.ModelIntegrityException
import com.manikant.valo.ai.llm.litertlm.BackendAttempt
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmEngine
import com.manikant.valo.ai.llm.litertlm.NoBackendLoadedException
import com.manikant.valo.ai.llm.litertlm.SharedPreferencesBackendStore
import com.manikant.valo.ai.llm.litertlm.SharedPreferencesVerifiedModelStore
import com.manikant.valo.ai.llm.litertlm.liteRtCacheDir
import com.manikant.valo.core.data.llm.ExtractionModel
import com.manikant.valo.core.data.llm.LiteReason
import com.manikant.valo.core.data.llm.LoadedExtractionModel
import com.manikant.valo.core.data.llm.ModelAvailability
import com.manikant.valo.core.data.llm.ModelUnavailableException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The pipeline's extraction model: Gemma 4 E2B on LiteRT-LM (Gate G1, #19), GPU with multi-token
 * prediction and CPU as the fallback. The same file and stores as the playground's
 * ([LiteRtPlaygroundRuntime]): pushed with adb into the app's external files dir, verified once
 * by size and SHA-256, and a backend that failed (or crashed the process) on this phone skipped.
 */
internal class LiteRtExtractionModel(private val context: Context) : ExtractionModel {

    private val modelFile: File by lazy {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        File(File(root, LiteRtPlaygroundRuntime.MODELS_DIR), LiteRtPlaygroundRuntime.MODEL_FILE)
    }

    private val integrity = LiteRtPlaygroundRuntime.GEMMA_4_E2B

    override val version: String = integrity.sha256

    override fun availability(): ModelAvailability =
        if (modelFile.isFile) ModelAvailability.Present else ModelAvailability.Missing(modelFile.absolutePath)

    override suspend fun load(): LoadedExtractionModel {
        val config = LiteRtLlmConfig(
            modelPath = modelFile.absolutePath,
            backends = listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu),
            modelIntegrity = integrity,
            modelVersion = integrity.sha256,
            cacheDir = withContext(Dispatchers.IO) { liteRtCacheDir(context).absolutePath },
            speculativeDecoding = true,
        )
        val engine = LiteRtLlmEngine(
            config,
            SharedPreferencesBackendStore(context),
            Dispatchers.IO,
            SharedPreferencesVerifiedModelStore(context),
        )
        try {
            engine.load()
        } catch (e: ModelIntegrityException) {
            throw ModelUnavailableException(LiteReason.Unverified(e.message.orEmpty()), e)
        } catch (e: NoBackendLoadedException) {
            throw ModelUnavailableException(reason(e.attempts), e)
        }
        val choice = checkNotNull(engine.backendChoice) { "Loaded without a backend choice" }
        return LoadedExtractionModel(engine, choice.backend.name.uppercase())
    }

    private fun reason(attempts: List<BackendAttempt>): LiteReason =
        if (attempts.isNotEmpty() && attempts.all { it.outcome == BackendAttempt.Outcome.ModelMissing }) {
            LiteReason.Missing(modelFile.absolutePath)
        } else {
            LiteReason.LoadFailed(
                attempts.joinToString("; ") { attempt ->
                    listOfNotNull(attempt.backend.name.uppercase(), attempt.outcome.name, attempt.detail)
                        .joinToString(" ")
                },
            )
        }
}

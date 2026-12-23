package com.manikant.valo.debug

import android.content.Context
import com.manikant.valo.ai.llm.VerifiedModelStore
import com.manikant.valo.ai.llm.litertlm.BackendAttempt
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmEngine
import com.manikant.valo.ai.llm.litertlm.NoBackendLoadedException
import com.manikant.valo.ai.llm.litertlm.SharedPreferencesBackendStore
import com.manikant.valo.ai.llm.litertlm.SharedPreferencesVerifiedModelStore
import com.manikant.valo.ai.llm.litertlm.liteRtCacheDir
import com.manikant.valo.ai.modelstore.ModelCatalog
import com.manikant.valo.ai.modelstore.ModelStorage
import com.manikant.valo.feature.debug.impl.playground.AttemptOutcome
import com.manikant.valo.feature.debug.impl.playground.AttemptReport
import com.manikant.valo.feature.debug.impl.playground.BackendMode
import com.manikant.valo.feature.debug.impl.playground.BackendReport
import com.manikant.valo.feature.debug.impl.playground.BackendSettings
import com.manikant.valo.feature.debug.impl.playground.BackendsFailedException
import com.manikant.valo.feature.debug.impl.playground.LoadedModel
import com.manikant.valo.feature.debug.impl.playground.PlaygroundRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The LLM playground's model on LiteRT-LM (debug builds only). The file is pushed with adb into the
 * app's external files dir, never bundled; without one there, the file Settings → Valo's brain
 * downloaded (`filesDir/models/`) is used. Loads use the app's backend and verified-file stores,
 * so a GPU that failed once is skipped and a checked file isn't hashed again.
 */
internal class LiteRtPlaygroundRuntime(private val context: Context) : PlaygroundRuntime {

    override val modelFile: File by lazy { debugModelFile(context, MODEL_FILE) }

    override val integrity = GEMMA_4_E2B

    override val verifiedModels: VerifiedModelStore by lazy { SharedPreferencesVerifiedModelStore(context) }

    private val backendStore by lazy { SharedPreferencesBackendStore(context) }

    override suspend fun load(settings: BackendSettings): LoadedModel {
        val config = LiteRtLlmConfig(
            modelPath = modelFile.absolutePath,
            backends = when (settings.mode) {
                BackendMode.Auto -> listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu)
                BackendMode.GpuOnly -> listOf(LiteRtBackend.Gpu)
                BackendMode.CpuOnly -> listOf(LiteRtBackend.Cpu)
            },
            modelIntegrity = integrity,
            modelVersion = integrity.sha256,
            cacheDir = withContext(Dispatchers.IO) { liteRtCacheDir(context).absolutePath },
            collectStats = true,
            speculativeDecoding = settings.speculativeDecoding,
        )
        val engine = LiteRtLlmEngine(config, backendStore, Dispatchers.IO, verifiedModels)
        try {
            engine.load()
        } catch (e: NoBackendLoadedException) {
            throw BackendsFailedException(e.attempts.map(::report))
        }
        val choice = checkNotNull(engine.backendChoice) { "Loaded without a backend choice" }
        val report = BackendReport(
            backend = choice.backend.name.uppercase(),
            attempts = choice.attempts.map(::report),
            speculativeDecoding = config.speculativeDecodingOn(choice.backend),
        )
        return LoadedModel(engine, report)
    }

    private fun report(attempt: BackendAttempt) = AttemptReport(
        backend = attempt.backend.name.uppercase(),
        outcome = when (attempt.outcome) {
            BackendAttempt.Outcome.Loaded -> AttemptOutcome.Loaded
            BackendAttempt.Outcome.Failed -> AttemptOutcome.Failed
            BackendAttempt.Outcome.ModelMissing -> AttemptOutcome.ModelMissing
            BackendAttempt.Outcome.FailedBefore -> AttemptOutcome.FailedBefore
            BackendAttempt.Outcome.CrashedBefore -> AttemptOutcome.CrashedBefore
        },
        detail = attempt.detail,
    )

    companion object {
        const val MODELS_DIR = ModelStorage.MODELS_DIR
        val MODEL_FILE = ModelCatalog.brain.fileName

        /**
         * litert-community/gemma-4-E2B-it-litert-lm, from the catalogue: Hugging Face's LFS hash
         * and size, the file the S1 bench measured on the Fold4 (#62, #81). One file for GPU and CPU.
         */
        val GEMMA_4_E2B = ModelCatalog.brain.integrity

        /**
         * Debug builds read [fileName] from the external files dir's `models/` when it was pushed
         * there with adb, else from the release location (`filesDir/models/`, the download) when
         * it is there; with neither, the adb path, so the developer screens say where to push it.
         */
        fun debugModelFile(context: Context, fileName: String): File {
            val pushed = File(File(context.getExternalFilesDir(null) ?: context.filesDir, MODELS_DIR), fileName)
            val downloaded = File(ModelStorage.modelsDir(context), fileName)
            return if (!pushed.isFile && downloaded.isFile) downloaded else pushed
        }
    }
}

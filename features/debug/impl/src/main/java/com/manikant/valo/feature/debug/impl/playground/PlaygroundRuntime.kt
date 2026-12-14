package com.manikant.valo.feature.debug.impl.playground

import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.ModelIntegrity
import com.manikant.valo.ai.llm.VerifiedModelStore
import java.io.File

/**
 * The on-device model the LLM playground runs. `:app`'s debug source set binds it to LiteRT-LM, so
 * this feature only sees `:ai:llm`'s interfaces (PROJECT §13) and release builds have neither.
 */
interface PlaygroundRuntime {

    /** Where the model file must be: under the app's external files dir, so `adb push` can write it. */
    val modelFile: File

    /** The size and SHA-256 the file must have, from the model catalogue. */
    val integrity: ModelIntegrity

    /** Files that matched [integrity]; the engine's own check before a load reads the same store. */
    val verifiedModels: VerifiedModelStore

    /**
     * Creates an engine for [settings] and loads the model. Throws
     * [com.manikant.valo.ai.llm.ModelIntegrityException] if the file isn't the expected one and
     * [BackendsFailedException] if no backend loads it (a missing file is one way).
     */
    suspend fun load(settings: BackendSettings): LoadedModel
}

/** Which processor may run the model. */
enum class BackendMode {
    /** GPU, and CPU if GPU fails (the app's default). */
    Auto,
    GpuOnly,
    CpuOnly,
}

/** @property speculativeDecoding multi-token prediction (MTP); the runtime uses it on GPU only. */
data class BackendSettings(val mode: BackendMode = BackendMode.Auto, val speculativeDecoding: Boolean = true)

/** A loaded engine and how its backend was picked. */
class LoadedModel(val engine: LlmEngine, val report: BackendReport)

/**
 * The backend the model runs on and what happened to each backend tried before it.
 *
 * @property speculativeDecoding whether MTP was asked for on this backend (GPU and the setting on).
 */
data class BackendReport(val backend: String, val attempts: List<AttemptReport>, val speculativeDecoding: Boolean) {
    /** A backend earlier in the order was skipped or failed. */
    val fellBack: Boolean get() = attempts.firstOrNull()?.backend != backend
}

/** One backend considered during a load. [detail] is the runtime's error, if any; never message text. */
data class AttemptReport(val backend: String, val outcome: AttemptOutcome, val detail: String? = null)

enum class AttemptOutcome {
    Loaded,

    /** Initialization threw; skipped on later loads of this model on this device. */
    Failed,

    /** The model file isn't there. */
    ModelMissing,

    /** Skipped: it failed on an earlier load. */
    FailedBefore,

    /** Skipped: the process died while initializing it last time. */
    CrashedBefore,
}

/** No backend loaded the model; [attempts] says why for each. */
class BackendsFailedException(val attempts: List<AttemptReport>) :
    IllegalStateException("No backend could load the model")

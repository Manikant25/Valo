package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.LlmEngine

/**
 * The on-device model the pipeline extracts with. `:app` binds it to the runtime (LiteRT-LM), so
 * `:core:data` sees only `:ai:llm`'s interfaces; a build without a runtime binds [NoExtractionModel].
 */
interface ExtractionModel {

    /** Whether a model could be loaded, without loading it: cheap (no hashing), called often. */
    fun availability(): ModelAvailability

    /** Identifies the model file (its SHA-256): a stored answer from another model isn't reused. */
    val version: String

    /**
     * Verifies the file and loads it. Throws [ModelUnavailableException] when it can't be used
     * (missing, not the expected file, no backend loads it); any other error means the same.
     */
    suspend fun load(): LoadedExtractionModel

    /**
     * The user asked to try again: forget earlier failures the model keeps itself, e.g. that its
     * process died too often to be started again.
     */
    fun resetFailures() = Unit
}

/** A loaded engine and the backend it runs on (`GPU`, `CPU`), for the developer screens. */
class LoadedExtractionModel(val engine: LlmEngine, val backend: String)

sealed interface ModelAvailability {
    /** This build has no model runtime. */
    data object NoRuntime : ModelAvailability

    /** The model file isn't on the phone. */
    data class Missing(val path: String) : ModelAvailability

    /** Lite mode by the device check (too little memory) or the user's choice: don't load it. */
    data object Off : ModelAvailability

    data object Present : ModelAvailability
}

/** Why the model can't be used; [ExtractionModel.load] throws it. Never carries message text. */
class ModelUnavailableException(val reason: LiteReason, cause: Throwable? = null) :
    Exception(reason.toString(), cause)

/** A build without a model runtime: the pipeline runs templates only. */
object NoExtractionModel : ExtractionModel {
    override fun availability() = ModelAvailability.NoRuntime

    override val version = "none"

    override suspend fun load(): LoadedExtractionModel = throw ModelUnavailableException(LiteReason.NoRuntime)
}

/** Whether the pipeline reads with the model, and if not, why. */
sealed interface ModelStatus {
    /** The model can't be used: messages no template reads wait in review (lite mode). */
    data class Lite(val reason: LiteReason) : ModelStatus

    /** Available; it loads when there is work for it. */
    data object Unloaded : ModelStatus

    data object Loading : ModelStatus

    data class Ready(val backend: String) : ModelStatus

    val isLite: Boolean get() = this is Lite
}

/** Why the pipeline runs templates only. */
sealed interface LiteReason {
    data object NoRuntime : LiteReason

    data object NoPrompts : LiteReason

    data class Missing(val path: String) : LiteReason

    /** The device check or the user chose Valo Lite ([ModelAvailability.Off]). */
    data object Off : LiteReason

    /** The file isn't the expected one (size or SHA-256). */
    data class Unverified(val detail: String) : LiteReason

    /** No backend could load it, or it failed while running. */
    data class LoadFailed(val detail: String) : LiteReason
}

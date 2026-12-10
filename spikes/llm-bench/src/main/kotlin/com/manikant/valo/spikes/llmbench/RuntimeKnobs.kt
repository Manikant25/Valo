package com.manikant.valo.spikes.llmbench

import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.Modality
import com.google.ai.edge.litertlm.ModelInfo
import kotlinx.serialization.Serializable

/** What the `.litertlm` file says about itself, read from its metadata without loading it. */
@Serializable
data class ModelInfoReport(
    val type: String? = null,
    val speculativeDecodingSupport: Boolean? = null,
    val textBackends: List<String> = emptyList(),
    val maxContextTokens: Int? = null,
    val minRuntimeVersion: String? = null,
    val error: String? = null,
)

/**
 * LiteRT-LM calls the Valo engine does not expose: the model file's metadata, and a reset of the
 * runtime's process-wide experimental flags. Speculative decoding is the engine's own setting now
 * ([com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig.speculativeDecoding], GPU only).
 */
@OptIn(ExperimentalApi::class)
object RuntimeKnobs {

    fun modelInfo(path: String): ModelInfoReport = runCatching {
        ModelInfo.from(path).use { info ->
            ModelInfoReport(
                type = info.modelType.toString(),
                speculativeDecodingSupport = (info as? ModelInfo.Llm)?.hasSpeculativeDecodingSupport(),
                textBackends = info.supportedBackends(Modality.TEXT).map { it.name },
                maxContextTokens = info.maxContextTokens(),
                minRuntimeVersion = info.minRuntimeVersion(),
            )
        }
    }.getOrElse { ModelInfoReport(error = "${it.javaClass.simpleName}: ${it.message}") }

    fun reset() {
        ExperimentalFlags.enableSpeculativeDecoding = null
        ExperimentalFlags.enableBenchmark = false
    }
}

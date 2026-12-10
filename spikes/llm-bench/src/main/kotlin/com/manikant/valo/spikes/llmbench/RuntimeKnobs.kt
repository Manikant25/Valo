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
 * LiteRT-LM switches the benchmark varies that the Valo engine does not expose. The runtime's
 * experimental flags are process-wide and read when an engine initialises; each run is a fresh
 * process, and [reset] puts them back afterwards anyway.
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

    /**
     * Speculative decoding (Gemma 4's multi-token prediction head), as AI Edge Gallery turns it on.
     * Null leaves the runtime default.
     */
    fun setSpeculativeDecoding(enabled: Boolean?) {
        ExperimentalFlags.enableSpeculativeDecoding = enabled
    }

    fun reset() {
        ExperimentalFlags.enableSpeculativeDecoding = null
        ExperimentalFlags.enableBenchmark = false
    }
}

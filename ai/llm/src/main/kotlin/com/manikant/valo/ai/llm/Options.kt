package com.manikant.valo.ai.llm

/** How a session is set up. Sampling is per session because runtimes fix it when a session opens. */
data class SessionOptions(
    /** Fixed instructions placed before every turn (role, rules, tool list, money snapshot). */
    val systemPrompt: String? = null,
    /** Read [systemPrompt] into the model now instead of on the first turn. Needs a [systemPrompt]. */
    val prefillSystemPrompt: Boolean = false,
    /** Allow [GenerationOptions.jsonSchema] on this session's turns. */
    val constrainedOutput: Boolean = false,
    val sampling: Sampling = Sampling.Greedy,
) {
    init {
        require(!prefillSystemPrompt || !systemPrompt.isNullOrEmpty()) {
            "prefillSystemPrompt needs a non-empty systemPrompt"
        }
    }
}

/** Options for one turn. */
data class GenerationOptions(
    /** Stop after this many output tokens; null leaves it to the runtime's limit. */
    val maxOutputTokens: Int? = null,
    /**
     * A JSON Schema the reply must match (grammar-constrained decoding, PROJECT.md §8). Null means
     * free text. Only on sessions opened with [SessionOptions.constrainedOutput].
     *
     * Needs [maxOutputTokens]: a schema that allows unbounded whitespace or arrays lets a
     * constrained reply decode until the context is full. There is no default cap because the
     * right one depends on the schema (an extracted transaction needs far fewer tokens than a
     * list), so a missing cap fails here rather than at run time.
     */
    val jsonSchema: String? = null,
) {
    init {
        require(maxOutputTokens == null || maxOutputTokens > 0) { "maxOutputTokens must be positive" }
        require(jsonSchema == null || jsonSchema.isNotBlank()) { "jsonSchema must not be blank" }
        require(jsonSchema == null || maxOutputTokens != null) {
            "jsonSchema needs maxOutputTokens: without a cap a constrained reply can run until the context is full"
        }
    }
}

/** Token sampling. Valo uses [Greedy] for extraction and tool calls so results are repeatable. */
data class Sampling(val temperature: Double, val topK: Int, val topP: Double, val seed: Int = 0) {
    init {
        require(temperature >= 0.0) { "temperature must be >= 0" }
        require(topK >= 1) { "topK must be >= 1" }
        require(topP > 0.0 && topP <= 1.0) { "topP must be in (0, 1]" }
    }

    companion object {
        /** Always the most likely token. */
        val Greedy = Sampling(temperature = 0.0, topK = 1, topP = 1.0)
    }
}

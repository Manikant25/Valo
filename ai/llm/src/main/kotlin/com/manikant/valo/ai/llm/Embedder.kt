package com.manikant.valo.ai.llm

/**
 * A local text-embedding model (PROJECT.md §4 `Retriever`): few-shot example search, fuzzy term →
 * filter resolution and merchant matching. Like [LlmEngine], runtime types stay out of this API.
 */
interface Embedder : AutoCloseable {

    val isLoaded: Boolean

    /** Loads the model. Safe to call again while loaded. */
    suspend fun load()

    /** Embeds one text. The vector is L2-normalised, so a dot product is the cosine similarity. */
    suspend fun embed(text: String, task: EmbeddingTask = EmbeddingTask.Similarity): FloatArray

    /** Embeds several texts, in order. Runtimes may batch them; the default embeds one at a time. */
    suspend fun embedAll(texts: List<String>, task: EmbeddingTask = EmbeddingTask.Similarity): List<FloatArray> =
        texts.map { embed(it, task) }

    /** Frees the model. */
    override fun close()
}

/**
 * What an embedding is for. Instruction-tuned embedding models (EmbeddingGemma) are trained with a
 * task prefix, and vectors made for one task compare best with vectors made for the same task.
 */
enum class EmbeddingTask {
    /** A short search query, compared against [Document]s. */
    Query,

    /** A text that queries are matched against (a few-shot example, a help article). */
    Document,

    /** Grouping similar short strings, such as merchant names. */
    Clustering,

    /** How alike two texts are. */
    Similarity,
}

/**
 * EmbeddingGemma's prompt format: each task has an instruction prefix (model card, "Prompt
 * instructions"). Kept here, not in a runtime module, so a llama.cpp or iOS runtime formats
 * inputs the same way and vectors stay comparable across runtimes.
 */
object EmbeddingGemmaPrompt {
    fun format(text: String, task: EmbeddingTask): String = when (task) {
        EmbeddingTask.Query -> "task: search result | query: $text"
        EmbeddingTask.Document -> "title: none | text: $text"
        EmbeddingTask.Clustering -> "task: clustering | query: $text"
        EmbeddingTask.Similarity -> "task: sentence similarity | query: $text"
    }
}

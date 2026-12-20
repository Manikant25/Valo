package com.manikant.valo.ai.assistant

import com.manikant.valo.ai.llm.Embedder
import com.manikant.valo.ai.llm.EmbeddingTask
import com.manikant.valo.ai.llm.VectorMath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/**
 * Picks examples by embedding similarity (PROJECT §4 `Retriever`): the bank's questions are
 * embedded once, the user's question for each turn, and the nearest win (brute-force cosine;
 * a few hundred vectors need no index).
 *
 * Embedding the bank takes a while on a phone (about 0.1 s a question on the Fold4's CPU), so it
 * runs in [scope] on the first question and is stored in [store], keyed by the model and the
 * bank's text: later launches read it back. Until the vectors are there, and if the embedder
 * fails, [fallback] picks.
 */
class EmbeddingExampleSelector(
    private val embedder: Embedder,
    /** Identifies the embedding model (its SHA-256): vectors from another model aren't reused. */
    private val modelVersion: String,
    private val bank: List<FewShotExample>,
    private val store: ExampleVectorStore,
    private val scope: CoroutineScope,
    private val fallback: ExampleSelector = LexicalExampleSelector(bank),
) : ExampleSelector {

    private val lock = Mutex()
    private var preparing: Job? = null

    @Volatile
    private var vectors: List<FloatArray>? = null

    /** The store key: the model and every question in order. */
    val key: String by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(modelVersion.toByteArray())
        bank.forEach {
            digest.update(0)
            digest.update(it.question.toByteArray())
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    override suspend fun select(question: String, count: Int): List<FewShotExample> {
        val ready = vectors
        if (ready == null) {
            startPreparing()
            return fallback.select(question, count)
        }
        return try {
            val query = embed(question)
            VectorMath.nearest(query, ready, count).map { bank[it.index] }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception) {
            // A runtime failure costs this question its retrieved examples, never the answer.
            fallback.select(question, count)
        }
    }

    /** Embeds the bank, or reads it from [store]; safe to call again. */
    suspend fun prepare() {
        if (vectors != null) return
        val stored = store.load(key)?.takeIf { it.size == bank.size }
        vectors = stored ?: lock.withLock {
            if (!embedder.isLoaded) embedder.load()
            embedder.embedAll(bank.map { it.question }, EmbeddingTask.Similarity).also { store.save(key, it) }
        }
    }

    /** Frees the embedding model; the bank's vectors stay, so the next question only reloads it. */
    fun release() = embedder.close()

    private fun startPreparing() {
        if (preparing?.isActive == true || bank.isEmpty()) return
        preparing = scope.launch {
            @Suppress("TooGenericExceptionCaught", "SwallowedException")
            try {
                prepare()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No vectors: the fallback keeps picking, and the next question tries again.
            }
        }
    }

    private suspend fun embed(question: String): FloatArray = lock.withLock {
        if (!embedder.isLoaded) embedder.load()
        embedder.embed(question, EmbeddingTask.Similarity)
    }
}

/** Where [EmbeddingExampleSelector] keeps the bank's vectors between launches. */
interface ExampleVectorStore {
    /** The vectors saved under [key], or null when there are none (or they can't be read). */
    fun load(key: String): List<FloatArray>?

    fun save(key: String, vectors: List<FloatArray>)

    companion object {
        /** Keeps nothing: the bank is embedded again on every launch. */
        val NONE = object : ExampleVectorStore {
            override fun load(key: String): List<FloatArray>? = null

            override fun save(key: String, vectors: List<FloatArray>) = Unit
        }
    }
}

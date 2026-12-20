package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.EmbeddingExampleSelector
import com.manikant.valo.ai.assistant.ExampleSelector
import com.manikant.valo.ai.assistant.ExampleVectorStore
import com.manikant.valo.ai.assistant.FewShotBank
import com.manikant.valo.ai.assistant.FewShotExample
import com.manikant.valo.ai.assistant.LexicalExampleSelector
import com.manikant.valo.ai.llm.Embedder
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** An embedding model ready to open, and its version (vectors from another version aren't reused). */
class VersionedEmbedder(val embedder: Embedder, val version: String)

/**
 * The embedding model the chat picks examples with. `:app` binds the runtime (debug builds:
 * EmbeddingGemma on LiteRT-LM); [NONE] means word overlap picks.
 */
fun interface ExampleEmbedderSource {
    /** A new embedder over the model file, or null when the model isn't on the phone. */
    fun open(): VersionedEmbedder?

    companion object {
        val NONE = ExampleEmbedderSource { null }
    }
}

/**
 * The chat's few-shot examples (PROJECT §8 job 2): the core bank plus the active region packs'
 * examples, picked by embedding when the model is on the phone, by word overlap otherwise. The
 * bank is rebuilt when the active packs change.
 */
class PackExampleSelector(
    private val regions: RegionPackSource,
    private val embedders: ExampleEmbedderSource,
    private val vectors: ExampleVectorStore,
    /** Where the bank is embedded, in the background, on the first question. */
    private val scope: CoroutineScope,
) : ExampleSelector {

    private val lock = Mutex()
    private var current: Pair<Set<String>, ExampleSelector>? = null

    override suspend fun select(question: String, count: Int): List<FewShotExample> = selector().select(question, count)

    /** Frees the embedding model (the app went to the background); the next question reloads it. */
    suspend fun release() = lock.withLock { (current?.second as? EmbeddingExampleSelector)?.release() }

    private suspend fun selector(): ExampleSelector {
        val active = regions.activeRegions()
        return lock.withLock {
            current?.takeIf { it.first == active.ids }?.second ?: build(active).also { next ->
                (current?.second as? EmbeddingExampleSelector)?.release()
                current = active.ids to next
            }
        }
    }

    private fun build(active: ActiveRegions): ExampleSelector {
        val bank = bank(active)
        val opened = embedders.open() ?: return LexicalExampleSelector(bank)
        return EmbeddingExampleSelector(opened.embedder, opened.version, bank, vectors, scope)
    }

    companion object {
        /** The core bank, then each active pack's examples in pack order. */
        fun bank(active: ActiveRegions): List<FewShotExample> = FewShotBank.core +
            active.packs.flatMap { pack -> pack.chatExamples.map { FewShotExample(it.question, it.reply) } }
    }
}

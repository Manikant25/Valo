package com.manikant.valo.ai.assistant

import com.manikant.valo.ai.llm.Embedder
import com.manikant.valo.ai.llm.EmbeddingTask
import com.manikant.valo.ai.llm.VectorMath
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EmbeddingExampleSelectorTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val bank = listOf(
        FewShotExample("spend groceries", "groceries"),
        FewShotExample("card balance owed", "owed"),
        FewShotExample("afford jacket", "afford"),
    )

    /**
     * Each word lights one of 64 dimensions, so texts sharing words are close. "jacket" and "coat"
     * share one on purpose: the embedding finds what word overlap can't.
     */
    private class WordEmbedder(var fail: Boolean = false) : Embedder {
        var loads = 0
        var bankEmbeds = 0
        override var isLoaded = false

        override suspend fun load() {
            loads++
            isLoaded = true
        }

        override suspend fun embed(text: String, task: EmbeddingTask): FloatArray {
            check(!fail) { "runtime failed" }
            check(isLoaded)
            val v = FloatArray(DIMENSIONS)
            text.lowercase().split(" ").forEach { word -> v[dimension(word)] += 1f }
            return VectorMath.normalize(v)
        }

        override suspend fun embedAll(texts: List<String>, task: EmbeddingTask): List<FloatArray> {
            bankEmbeds++
            return texts.map { embed(it, task) }
        }

        override fun close() {
            isLoaded = false
        }

        private fun dimension(word: String): Int {
            val canonical = if (word == "coat") "jacket" else word
            return Math.floorMod(canonical.hashCode(), DIMENSIONS)
        }
    }

    private fun TestScope.selector(embedder: Embedder, store: ExampleVectorStore = ExampleVectorStore.NONE) =
        EmbeddingExampleSelector(embedder, "model-1", bank, store, scope = backgroundScope)

    @Test
    fun `word overlap picks until the bank is embedded, then the embedding does`() = runTest {
        val embedder = WordEmbedder()
        // In the test's own scope, so advanceUntilIdle runs the bank's embedding.
        val selector = EmbeddingExampleSelector(embedder, "model-1", bank, ExampleVectorStore.NONE, scope = this)
        // No shared word with any question: the fallback keeps bank order.
        assertEquals("groceries", selector.select("new coat", 1).single().reply)
        advanceUntilIdle()
        assertEquals("afford", selector.select("new coat", 1).single().reply)
        assertEquals(1, embedder.bankEmbeds)
    }

    @Test
    fun `stored vectors are read back instead of embedding the bank again`() = runTest {
        val store = FileExampleVectorStore(folder.root.resolve("vectors.bin"))
        selector(WordEmbedder(), store).prepare()

        val second = WordEmbedder()
        val selector = selector(second, store)
        selector.prepare()
        assertEquals(0, second.bankEmbeds)
        assertEquals("owed", selector.select("what do I owe on my card", 1).single().reply)
    }

    @Test
    fun `another model's vectors aren't used`() = runTest {
        val store = FileExampleVectorStore(folder.root.resolve("vectors.bin"))
        val first = selector(WordEmbedder(), store)
        first.prepare()
        val other = EmbeddingExampleSelector(WordEmbedder(), "model-2", bank, store, scope = backgroundScope)
        assertNull(store.load(other.key))
    }

    @Test
    fun `a failing embedder leaves the word overlap picking`() = runTest {
        val embedder = WordEmbedder()
        val selector = selector(embedder)
        selector.prepare()
        embedder.fail = true
        assertEquals("groceries", selector.select("groceries", 1).single().reply)
    }

    @Test
    fun `release frees the model and the next question loads it again`() = runTest {
        val embedder = WordEmbedder()
        val selector = selector(embedder)
        selector.prepare()
        selector.release()
        assertEquals(false, embedder.isLoaded)
        selector.select("card", 1)
        assertEquals(2, embedder.loads)
    }

    private companion object {
        const val DIMENSIONS = 64
    }
}

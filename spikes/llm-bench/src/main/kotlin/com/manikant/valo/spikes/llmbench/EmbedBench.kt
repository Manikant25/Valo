package com.manikant.valo.spikes.llmbench

import com.manikant.valo.ai.llm.Embedder
import com.manikant.valo.ai.llm.EmbeddingTask
import com.manikant.valo.ai.llm.VectorMath
import kotlinx.serialization.Serializable

@Serializable
data class NeighbourExample(val query: String, val expected: String, val top3: List<String>)

@Serializable
data class EmbedRunResult(
    val loadMs: Double,
    val dimensions: Int,
    val strings: Int,
    /** 1,000 strings, one runtime call each. */
    val oneByOneMs: Double,
    /** The same 1,000 strings through the batch API. */
    val batchMs: Double,
    val batchSize: Int,
    val queries: Int,
    /** Queries whose nearest corpus string is the same merchant. */
    val top1Hits: Int,
    val top5Hits: Int,
    val examples: List<NeighbourExample>,
)

/**
 * Times embedding 1,000 fictional merchant strings, then a nearest-neighbour sanity check: noisy
 * POS descriptors and VPAs should land on the same merchant's strings.
 */
class EmbedBench(private val memory: MemoryProbe, private val log: (String) -> Unit) {

    suspend fun run(embedder: Embedder, batchSize: Int): EmbedRunResult {
        val loadMs = timeMs { embedder.load() }
        memory.snapshot("after_load")
        val corpus = MerchantCorpus.corpus()
        val texts = corpus.map { it.text }
        val task = EmbeddingTask.Clustering

        lateinit var single: List<FloatArray>
        val oneByOneMs = timeMs { single = texts.map { embedder.embed(it, task) } }
        log("1,000 one by one: ${oneByOneMs.toInt()} ms")
        lateinit var batched: List<FloatArray>
        val batchMs = timeMs { batched = embedder.embedAll(texts, task) }
        log("1,000 batched: ${batchMs.toInt()} ms")
        memory.snapshot("after_embed")
        check(batched.size == single.size) { "Batch returned ${batched.size} vectors" }

        val queries = MerchantCorpus.queries(NN_QUERIES)
        val queryVectors = embedder.embedAll(queries.map { it.text }, task)
        val ranked = queryVectors.map { VectorMath.nearest(it, single, k = TOP_K) }
        val top1 = queries.indices.count { corpus[ranked[it].first().index].merchantId == queries[it].merchantId }
        val top5 = queries.indices.count { q -> ranked[q].any { corpus[it.index].merchantId == queries[q].merchantId } }
        log("nearest neighbour: top1 $top1/$NN_QUERIES, top5 $top5/$NN_QUERIES")
        embedder.close()

        return EmbedRunResult(
            loadMs = loadMs,
            dimensions = single.first().size,
            strings = texts.size,
            oneByOneMs = oneByOneMs,
            batchMs = batchMs,
            batchSize = batchSize,
            queries = queries.size,
            top1Hits = top1,
            top5Hits = top5,
            examples = queries.take(EXAMPLES).mapIndexed { i, q ->
                NeighbourExample(
                    query = q.text,
                    expected = MerchantCorpus.name(q.merchantId),
                    top3 = ranked[i].take(TOP_3).map { texts[it.index] },
                )
            },
        )
    }

    private companion object {
        const val NN_QUERIES = 50
        const val TOP_K = 5
        const val TOP_3 = 3
        const val EXAMPLES = 10
    }
}

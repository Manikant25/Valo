package com.manikant.valo.ai.llm

import kotlin.math.sqrt

/** Small vector helpers for embedding search. Brute force is enough for a few thousand vectors. */
object VectorMath {

    /** Cosine similarity in [-1, 1]. Zero vectors have no direction, so they score 0. */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        require(a.size == b.size) { "Vectors differ in size: ${a.size} vs ${b.size}" }
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i].toDouble() * b[i]
            normA += a[i].toDouble() * a[i]
            normB += b[i].toDouble() * b[i]
        }
        if (normA == 0.0 || normB == 0.0) return 0f
        return (dot / (sqrt(normA) * sqrt(normB))).toFloat()
    }

    /** Returns [v] scaled to length 1, or a copy of [v] if it is all zeros. */
    fun normalize(v: FloatArray): FloatArray {
        var sum = 0.0
        for (x in v) sum += x.toDouble() * x
        if (sum == 0.0) return v.copyOf()
        val inv = (1.0 / sqrt(sum)).toFloat()
        return FloatArray(v.size) { v[it] * inv }
    }

    /**
     * The [k] entries of [corpus] most similar to [query], best first. Ties keep corpus order.
     * Each result is the corpus index and its cosine similarity.
     */
    fun nearest(query: FloatArray, corpus: List<FloatArray>, k: Int): List<Neighbour> {
        require(k >= 0) { "k must be >= 0" }
        return corpus.asSequence()
            .mapIndexed { index, v -> Neighbour(index, cosine(query, v)) }
            .sortedWith(compareByDescending<Neighbour> { it.similarity }.thenBy { it.index })
            .take(k)
            .toList()
    }

    data class Neighbour(val index: Int, val similarity: Float)
}

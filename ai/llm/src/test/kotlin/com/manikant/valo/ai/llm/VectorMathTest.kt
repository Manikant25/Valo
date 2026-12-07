package com.manikant.valo.ai.llm

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VectorMathTest {

    @Test
    fun `cosine of parallel, orthogonal and opposite vectors`() {
        val x = floatArrayOf(1f, 0f)
        assertEquals(1f, VectorMath.cosine(x, floatArrayOf(3f, 0f)), EPS)
        assertEquals(0f, VectorMath.cosine(x, floatArrayOf(0f, 2f)), EPS)
        assertEquals(-1f, VectorMath.cosine(x, floatArrayOf(-1f, 0f)), EPS)
    }

    @Test
    fun `cosine with a zero vector is zero`() {
        assertEquals(0f, VectorMath.cosine(floatArrayOf(0f, 0f), floatArrayOf(1f, 1f)), EPS)
    }

    @Test
    fun `cosine rejects vectors of different sizes`() {
        assertThrows(IllegalArgumentException::class.java) {
            VectorMath.cosine(floatArrayOf(1f), floatArrayOf(1f, 2f))
        }
    }

    @Test
    fun `normalize scales to unit length and leaves zero vectors alone`() {
        assertArrayEquals(floatArrayOf(0.6f, 0.8f), VectorMath.normalize(floatArrayOf(3f, 4f)), EPS)
        assertArrayEquals(floatArrayOf(0f, 0f), VectorMath.normalize(floatArrayOf(0f, 0f)), EPS)
    }

    @Test
    fun `nearest returns the k most similar entries, best first, ties in corpus order`() {
        val corpus = listOf(
            floatArrayOf(0f, 1f),
            floatArrayOf(1f, 0.1f),
            floatArrayOf(1f, 0f),
            floatArrayOf(2f, 0f),
        )
        val result = VectorMath.nearest(floatArrayOf(1f, 0f), corpus, k = 3)

        assertEquals(listOf(2, 3, 1), result.map { it.index })
        assertEquals(1f, result[0].similarity, EPS)
    }

    @Test
    fun `nearest with k larger than the corpus returns everything`() {
        val result = VectorMath.nearest(floatArrayOf(1f), listOf(floatArrayOf(1f)), k = 5)
        assertEquals(1, result.size)
    }

    private companion object {
        const val EPS = 1e-5f
    }
}

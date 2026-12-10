package com.manikant.valo.spikes.llmbench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantCorpusTest {

    @Test
    fun `corpus has 1000 distinct strings and every merchant's plain name`() {
        val corpus = MerchantCorpus.corpus()
        assertEquals(1_000, corpus.size)
        assertEquals(1_000, corpus.map { it.text }.toSet().size)
        val names = corpus.map { it.text }.toSet()
        assertTrue((0 until MerchantCorpus.merchantCount).all { MerchantCorpus.name(it) in names })
    }

    @Test
    fun `same seed gives the same corpus`() {
        assertEquals(MerchantCorpus.corpus(), MerchantCorpus.corpus())
    }

    @Test
    fun `queries are noisy forms of their merchant`() {
        val queries = MerchantCorpus.queries(20)
        assertEquals(20, queries.size)
        queries.forEach { q ->
            val joined = MerchantCorpus.name(q.merchantId).replace(" ", "")
            assertTrue(q.text, q.text.contains(joined, ignoreCase = true))
        }
    }
}

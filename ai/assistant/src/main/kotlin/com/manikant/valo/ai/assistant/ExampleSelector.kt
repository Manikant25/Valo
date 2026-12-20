package com.manikant.valo.ai.assistant

import kotlin.math.ln

/** Picks the few-shot examples for a question (PROJECT §8 job 2: the top 3 from the bank). */
fun interface ExampleSelector {
    /** Up to [count] examples, closest first. */
    suspend fun select(question: String, count: Int): List<FewShotExample>

    companion object {
        /** The same examples for every question: before retrieval, and for ablations. */
        fun fixed(examples: List<FewShotExample>) = ExampleSelector { _, count -> examples.take(count) }
    }
}

/**
 * Picks the examples that share the most words with the question, rarer words counting more
 * (inverse document frequency over the bank). Needs no model, so it is the fallback while the
 * embedding model is missing or still embedding the bank. Words are runs of letters or digits in
 * any script, so Devanagari works as well as Latin.
 */
class LexicalExampleSelector(private val bank: List<FewShotExample>) : ExampleSelector {

    private val words: List<Set<String>> = bank.map { words(it.question) }

    private val weight: Map<String, Double> = run {
        val documents = words.size.toDouble()
        words.flatten().groupingBy { it }.eachCount().mapValues { (_, count) -> ln((documents + 1) / count) + 1 }
    }

    override suspend fun select(question: String, count: Int): List<FewShotExample> {
        val asked = words(question)
        return bank.indices
            .map { index -> index to asked.sumOf { word -> if (word in words[index]) weight.getValue(word) else 0.0 } }
            .sortedWith(compareByDescending<Pair<Int, Double>> { it.second }.thenBy { it.first })
            .take(count)
            .map { bank[it.first] }
    }

    private fun words(text: String): Set<String> =
        WORD.findAll(text.lowercase()).map { it.value }.filter { it !in STOP_WORDS }.toSet()

    private companion object {
        val WORD = Regex("""[\p{L}\p{M}\p{N}]+""")

        /** Words in nearly every question, which say nothing about which tool it needs. */
        val STOP_WORDS = setOf("i", "my", "me", "the", "a", "an", "of", "on", "in", "to", "is", "did", "do", "how")
    }
}

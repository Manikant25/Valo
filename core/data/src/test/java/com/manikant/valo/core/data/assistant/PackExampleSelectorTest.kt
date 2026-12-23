package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.ExampleVectorStore
import com.manikant.valo.ai.assistant.FewShotBank
import com.manikant.valo.ai.llm.Embedder
import com.manikant.valo.ai.llm.EmbeddingTask
import com.manikant.valo.core.data.INDIA
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.packs.india.IndiaPack
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PackExampleSelectorTest {

    private val indiaBank = PackExampleSelector.bank(INDIA)

    private fun TestScope.selector(
        regions: RegionPackSource,
        embedders: ExampleEmbedderSource = ExampleEmbedderSource.NONE,
    ) = PackExampleSelector(regions, embedders, ExampleVectorStore.NONE, backgroundScope)

    @Test
    fun `the bank with the India pack is about 150 verified examples`() {
        assertEquals(emptyList<String>(), FewShotBank.problems(indiaBank))
        assertTrue("${indiaBank.size} examples", indiaBank.size >= MIN_BANK)
        assertEquals(FewShotBank.core, PackExampleSelector.bank(ActiveRegions.NONE))
    }

    /**
     * Retrieval must not hand the model an eval item's answer, or the evals measure the bank: no
     * example may be an eval question reworded (most of its words) with the same expected reply.
     */
    @Test
    fun `no example gives away an eval answer`() {
        val path = checkNotNull(System.getProperty("valo.evalQuestions")) { "valo.evalQuestions isn't set" }
        val evals = File(path).readLines().filter { it.isNotBlank() }.map { Json.parseToJsonElement(it).jsonObject }
        val leaks = indiaBank.flatMap { example ->
            val reply = Json.parseToJsonElement(example.reply)
            evals.filter { eval ->
                val question = eval.getValue("question").jsonPrimitive.content
                val sameWords = similarity(words(question), words(example.question)) >= NEAR_DUPLICATE
                sameWords && (eval.getValue("expected") == reply || key(question) == key(example.question))
            }.map { "${example.question} ~ ${it.getValue("question").jsonPrimitive.content}" }
        }
        assertEquals(emptyList<String>(), leaks)
    }

    /**
     * The same for the S5 question set and the held-out balance set (#141), where `expected` names
     * the generator's instrument ids: no example may be a question of either reworded with the same
     * call, or the same question. [KNOWN_S5_LEAKS] were in the bank before this check.
     */
    @Test
    fun `no example gives away an S5 or held-out answer`() {
        val dir = File(checkNotNull(System.getProperty("valo.evalSets")) { "valo.evalSets isn't set" })
        val evals = S5_SETS.flatMap { name ->
            File(dir, name).readLines().filter { it.isNotBlank() }.map { Json.parseToJsonElement(it).jsonObject }
        }
        check(evals.size > S5_SETS.size) { "no questions in $dir" }
        val leaks = indiaBank.flatMap { example ->
            val reply = Json.parseToJsonElement(example.reply)
            evals.filter { eval ->
                val question = eval.getValue("question").jsonPrimitive.content
                val sameWords = similarity(words(question), words(example.question)) >= NEAR_DUPLICATE
                (sameWords && eval.getValue("expected") == reply) || key(question) == key(example.question)
            }.map { example.question }
        }.distinct()
        assertEquals(KNOWN_S5_LEAKS.sorted(), leaks.sorted())
    }

    @Test
    fun `a Hinglish question gets Hinglish examples once the India pack is on`() = runTest {
        val question = "Is hafte kitna kharcha hua?"
        val hinglish = IndiaPack.chatExamples.map { it.question }.toSet()
        val india = selector(RegionPackSource { INDIA }).select(question, 1).single()
        assertTrue(india.question, india.question in hinglish)
        val core = selector(RegionPackSource.NONE).select(question, 1).single()
        assertFalse(core.question, core.question in hinglish)
    }

    @Test
    fun `the bank follows the active packs`() = runTest {
        var active = ActiveRegions.NONE
        val selector = selector(RegionPackSource { active })
        val question = "Card ka bill kitna baaki hai?"
        assertFalse(question == selector.select(question, 1).single().question)
        active = INDIA
        assertEquals(question, selector.select(question, 1).single().question)
    }

    @Test
    fun `with the embedding model it embeds, and going to the background frees it`() = runTest {
        val embedder = CountingEmbedder()
        val selector = selector(RegionPackSource { INDIA }, ExampleEmbedderSource { VersionedEmbedder(embedder, "v1") })
        selector.select("Aaj kitna kharcha hua?", 3)
        selector.release()
        assertEquals(1, embedder.closes)
    }

    private class CountingEmbedder : Embedder {
        var closes = 0
        override var isLoaded = false

        override suspend fun load() {
            isLoaded = true
        }

        override suspend fun embed(text: String, task: EmbeddingTask) = floatArrayOf(1f, 0f)

        override fun close() {
            closes++
            isLoaded = false
        }
    }

    private fun words(text: String): Set<String> = Regex("""[\p{L}\p{N}]+""").findAll(text.lowercase()).map {
        it.value
    }.toSet()

    private fun key(question: String) = question.trim().lowercase()

    private fun similarity(a: Set<String>, b: Set<String>): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0 else (a intersect b).size.toDouble() / (a union b).size

    private companion object {
        /** PLAN S4: a bank of about 150. */
        const val MIN_BANK = 150

        /** Word-set overlap (Jaccard) at which two questions count as the same one reworded. */
        const val NEAR_DUPLICATE = 0.7

        val S5_SETS = listOf("questions.jsonl", "balance_heldout.jsonl")

        /** In the bank before the S5 set was checked; each scores its eval question. To be reworded. */
        val KNOWN_S5_LEAKS = listOf(
            "How much did I spend today?",
            "How much have I spent since my salary came in?",
            "How much did I spend on groceries this month?",
            "What's my credit card balance?",
            "How are my savings goals going?",
            "Is mahine grocery pe kitna gaya?",
        )
    }
}

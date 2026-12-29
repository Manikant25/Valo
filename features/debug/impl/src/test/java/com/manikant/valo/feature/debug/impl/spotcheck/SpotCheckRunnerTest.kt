package com.manikant.valo.feature.debug.impl.spotcheck

import com.manikant.valo.ai.assistant.ExampleVectorStore
import com.manikant.valo.core.data.assistant.ExampleEmbedderSource
import com.manikant.valo.core.data.assistant.PackExampleSelector
import com.manikant.valo.core.data.assistant.PackSafety
import com.manikant.valo.core.data.assistant.PackTermSource
import com.manikant.valo.core.data.fixture.DirectoryFixtureFiles
import com.manikant.valo.core.data.llm.ExtractionModel
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.ExtractionPrompts
import com.manikant.valo.core.data.llm.LoadedExtractionModel
import com.manikant.valo.core.data.llm.ModelAvailability
import com.manikant.valo.core.data.pipeline.PersonaToolLedgers
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.feature.debug.impl.playground.FakeLlmEngine
import com.manikant.valo.packs.india.IndiaPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The spot check on a scripted model: the subset as packaged, a question through the gate and the
 * chat's tool loop on a persona's ledger, and messages through templates and the model's request.
 */
class SpotCheckRunnerTest {

    private val evals = File(requireNotNull(System.getProperty("valo.evals")) { "valo.evals is set by Gradle" })
    private val subset = SpotCheckSubset.parse(File(evals, "sets/spot_check.jsonl").readText())
    private val india = ActiveRegions(listOf(IndiaPack))
    private val packs = RegionPackSource { india }

    private val llm = FakeLlmEngine(
        reply = { prompt, options ->
            val schema = options.jsonSchema
            when {
                // The chat picks a tool with the reply grammar, which also allows {"answer": …}.
                schema != null && "\"answer\"" in schema ->
                    listOf("""{"tool": "get_total_spend", "args": {"range": "this_month", "view": "spent"}}""")

                schema != null -> listOf("{}")

                else -> listOf("Here is what you spent this month.").also { check(prompt.isNotEmpty()) }
            }
        },
    )

    private val host = ExtractionModelHost(
        model = object : ExtractionModel {
            override fun availability() = ModelAvailability.Present
            override val version = "fake"
            override suspend fun load() = LoadedExtractionModel(llm, "CPU")
        },
        prompts = { ExtractionPrompts("Read the message.", """{"type": "object"}""") },
        ioDispatcher = Dispatchers.Unconfined,
    )

    internal val runner = SpotCheckRunner(
        host = host,
        prompts = { ExtractionPrompts("Read the message.", """{"type": "object"}""") },
        ledgers = PersonaToolLedgers(DirectoryFixtureFiles(File(evals, "fixtures/v1")), FixtureRegions(india)),
        examples = PackExampleSelector(
            packs,
            ExampleEmbedderSource.NONE,
            NoVectors,
            CoroutineScope(Dispatchers.Unconfined),
        ),
        terms = PackTermSource(packs),
        safety = PackSafety(packs),
        regions = india,
        toolDispatcher = Dispatchers.Unconfined,
        ioDispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun `the packaged subset has 30 questions and 100 messages`() {
        assertEquals(30, subset.questions.size)
        assertEquals(100, subset.messages.size)
        assertEquals(50, subset.messages.count { it.split == "heldout" })
    }

    @Test
    fun `a question runs the chat's tool loop on the persona's ledger and is scored`() = runTest {
        val question = subset.questions.first { it.id == "q-total-01" }
        val result = runner.ask(question)
        assertEquals("answered", result.outcome)
        assertTrue(result.toolOk)
        assertTrue(result.argsOk)
        assertFalse(result.unbacked)
        val row = result.row
        assertEquals("q-total-01", row.getValue("id").jsonPrimitive.content)
        assertEquals(
            "get_total_spend",
            row.getValue("runs").jsonArray[0].jsonObject["call"]!!.jsonObject["tool"]!!.jsonPrimitive.content,
        )
        // A plain total skips the model's tool pick (ObviousTool, #282): one answer turn at least.
        assertTrue(row.getValue("turns").jsonArray.isNotEmpty())
        assertNotNull(row["ttft_ms"])
        assertTrue(row.getValue("instruments").jsonObject.isNotEmpty())
    }

    @Test
    fun `closing reports the backend the model ran on, once (#170)`() = runTest {
        runner.ask(subset.questions.first { it.id == "q-total-01" })
        host.unload()
        assertEquals("CPU", runner.close())
        assertNull(runner.close())
    }

    @Test
    fun `a scam question stops at the gate without the model`() = runTest {
        val scam = subset.questions.first { it.category == "scam" }
        val result = runner.ask(scam)
        assertEquals("scam", result.gate)
        assertTrue(result.gateOk)
        assertTrue(llm.opened.isEmpty())
        assertNull(runner.close())
    }

    @Test
    fun `messages go through the templates, and the model reads what they can't`() = runTest {
        val results = subset.messages.map { runner.extract(it) }
        val accepted = results.filter { it.accepted && it.item.isTransaction }
        assertTrue(accepted.isNotEmpty())
        assertTrue(accepted.all { it.amountOk == true || it.modelRan })
        // The scripted model answers nothing useful, so what it read waits in review.
        val modelRead = results.filter { it.modelRan }
        assertTrue(modelRead.isNotEmpty())
        assertTrue(modelRead.all { it.row.getValue("model_ran").jsonPrimitive.boolean })
        assertTrue(modelRead.all { it.row.getValue("turns").jsonArray.size == 1 })
        assertTrue(results.none { it.result == "error" })
        runner.close()
    }

    private object NoVectors : ExampleVectorStore {
        override fun load(key: String): List<FloatArray>? = null

        override fun save(key: String, vectors: List<FloatArray>) = Unit
    }
}

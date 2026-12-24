package com.manikant.valo.feature.debug.impl.spotcheck

import com.manikant.valo.feature.debug.impl.FakePipelineRepository
import com.manikant.valo.feature.debug.impl.MainDispatcherRule
import com.manikant.valo.feature.debug.impl.playground.PlaygroundAssets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/** A run from the screen: every question, then the export with the device and the metrics. */
class SpotCheckViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val setup = SpotCheckRunnerTest()
    private val evals = File(requireNotNull(System.getProperty("valo.evals")) { "valo.evals is set by Gradle" })
    private val assets = PlaygroundAssets { name -> File(evals, "sets/$name").takeIf { it.isFile }?.readText() }

    private var written: Triple<String, List<JsonObject>, JsonObject>? = null
    private val files = SpotCheckFiles { name, rows, summary ->
        written = Triple(name, rows, summary)
        "/files/spotcheck/$name.jsonl"
    }

    private fun viewModel(assets: PlaygroundAssets = this.assets) = SpotCheckViewModel(
        runners = { setup.runner },
        assets = assets,
        files = files,
        device = { DeviceInfo("Maker", "Phone", "SoC", "16", "0.1.0") },
        modelVersion = { "fake/1" },
        repository = FakePipelineRepository(),
        ioDispatcher = Dispatchers.Unconfined,
    )

    @Test
    fun `reads the packaged subset`() {
        assertEquals(SubsetState.Ready(30, 100), viewModel().uiState.value.subset)
        assertEquals(SubsetState.Missing, viewModel(assets = { null }).uiState.value.subset)
    }

    @Test
    fun `a questions run scores every question and exports them`() = runTest {
        val viewModel = viewModel()
        viewModel.run(SpotCheckScope.Questions)
        val state = viewModel.uiState.value
        assertFalse(state.running)
        assertEquals(30, state.questions.size)
        assertEquals(30, state.questionSummary.gate.hits)
        assertEquals(0, state.questionSummary.errors)
        val (name, rows, summary) = requireNotNull(written)
        assertTrue(name.startsWith("spotcheck-"))
        assertEquals(30, rows.size)
        assertEquals("/files/spotcheck/$name.jsonl", state.exportedTo)
        assertEquals("Maker Phone", summary.getValue("device").jsonPrimitive.content)
        assertEquals("fake/1", summary.getValue("model").jsonPrimitive.content)
        assertEquals("CPU", summary.getValue("backend").jsonPrimitive.content)
        assertTrue(summary.getValue("complete").jsonPrimitive.content.toBoolean())
        assertEquals(30, summary.getValue("questions").jsonObject.getValue("questions").jsonPrimitive.int)
        assertNull(state.error)
    }
}

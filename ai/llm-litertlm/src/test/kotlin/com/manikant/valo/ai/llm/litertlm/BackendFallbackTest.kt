package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.litertlm.BackendAttempt.Outcome
import com.manikant.valo.ai.llm.litertlm.BackendFallback.Candidate
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend.Cpu
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend.Gpu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException

class BackendFallbackTest {

    private val store = InMemoryBackendStore()
    private val order = listOf(Candidate(Gpu, "model-gpu.litertlm"), Candidate(Cpu, "model.litertlm"))

    /** Stands in for native init: records what was tried and fails for the backends in [failing]. */
    private class FakeInit(private val failing: Map<LiteRtBackend, Exception> = emptyMap()) {
        val tried = mutableListOf<Candidate>()

        fun open(candidate: Candidate): String {
            tried += candidate
            failing[candidate.backend]?.let { throw it }
            return "engine on ${candidate.backend}"
        }
    }

    @Test
    fun `uses the first backend that initializes`() {
        val init = FakeInit()
        val (engine, choice) = BackendFallback(store, "v1").load(order, init::open)

        assertEquals("engine on Gpu", engine)
        assertEquals(Gpu, choice.backend)
        assertEquals("model-gpu.litertlm", choice.modelPath)
        assertFalse(choice.fellBack)
        assertEquals(BackendRecord(chosen = Gpu), store.read("v1"))
    }

    @Test
    fun `falls back to CPU when GPU init throws, and skips GPU next time`() {
        val first = FakeInit(failing = mapOf(Gpu to IllegalStateException("OpenCL not found")))
        val (_, choice) = BackendFallback(store, "v1").load(order, first::open)

        assertEquals(Cpu, choice.backend)
        assertTrue(choice.fellBack)
        assertEquals(listOf(Outcome.Failed, Outcome.Loaded), choice.attempts.map { it.outcome })
        assertTrue(choice.attempts.first().detail.orEmpty().contains("OpenCL not found"))
        assertEquals(BackendRecord(chosen = Cpu, failed = setOf(Gpu)), store.read("v1"))

        val next = FakeInit()
        val (_, nextChoice) = BackendFallback(store, "v1").load(order, next::open)
        assertEquals(listOf(Cpu), next.tried.map { it.backend })
        assertEquals(listOf(Outcome.FailedBefore, Outcome.Loaded), nextChoice.attempts.map { it.outcome })
    }

    @Test
    fun `writes the loading marker before native init and clears it after`() {
        val seenDuringInit = mutableListOf<LiteRtBackend?>()
        BackendFallback(store, "v1").load(order) { candidate ->
            seenDuringInit += store.read("v1")?.loading
            if (candidate.backend == Gpu) error("GPU init failed")
            "engine"
        }

        assertEquals(listOf(Gpu, Cpu), seenDuringInit)
        assertNull(store.read("v1")?.loading)
    }

    @Test
    fun `a marker left by a crash during GPU init sends the next launch straight to CPU`() {
        // The process died inside GPU init: the marker was written and never cleared.
        store.write("v1", BackendRecord(loading = Gpu))

        val init = FakeInit()
        val (_, choice) = BackendFallback(store, "v1").load(order, init::open)

        assertEquals(listOf(Cpu), init.tried.map { it.backend })
        assertEquals(listOf(Outcome.CrashedBefore, Outcome.Loaded), choice.attempts.map { it.outcome })
        assertEquals(BackendRecord(chosen = Cpu, failed = setOf(Gpu)), store.read("v1"))
    }

    @Test
    fun `the last backend is always tried, even after it failed`() {
        store.write("v1", BackendRecord(failed = setOf(Gpu, Cpu)))

        val init = FakeInit()
        val (_, choice) = BackendFallback(store, "v1").load(order, init::open)

        assertEquals(Cpu, choice.backend)
        assertEquals(BackendRecord(chosen = Cpu, failed = setOf(Gpu)), store.read("v1"))
    }

    @Test
    fun `a missing model file moves on without remembering a failure`() {
        val init = FakeInit(failing = mapOf(Gpu to FileNotFoundException("model-gpu.litertlm")))
        val (_, choice) = BackendFallback(store, "v1").load(order, init::open)

        assertEquals(Cpu, choice.backend)
        assertEquals(Outcome.ModelMissing, choice.attempts.first().outcome)
        assertEquals(BackendRecord(chosen = Cpu), store.read("v1"))
    }

    @Test
    fun `throws with every attempt when no backend loads`() {
        val gpuError = IllegalStateException("gpu")
        val cpuError = IllegalStateException("cpu")
        val init = FakeInit(failing = mapOf(Gpu to gpuError, Cpu to cpuError))

        val error = assertThrows(NoBackendLoadedException::class.java) {
            BackendFallback(store, "v1").load(order, init::open)
        }

        assertEquals(listOf(Outcome.Failed, Outcome.Failed), error.attempts.map { it.outcome })
        assertEquals(listOf(gpuError, cpuError), error.suppressed.toList())
        assertEquals(BackendRecord(failed = setOf(Gpu, Cpu)), store.read("v1"))
    }

    @Test
    fun `each model version keeps its own record`() {
        store.write("v1", BackendRecord(chosen = Cpu, failed = setOf(Gpu)))

        val init = FakeInit()
        val (_, choice) = BackendFallback(store, "v2").load(order, init::open)

        assertEquals(Gpu, choice.backend)
        assertEquals(BackendRecord(chosen = Cpu, failed = setOf(Gpu)), store.read("v1"))
    }
}

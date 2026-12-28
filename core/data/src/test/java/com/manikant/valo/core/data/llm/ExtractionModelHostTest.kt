package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.remote.LlmProcessDiedException
import com.manikant.valo.ai.llm.remote.LlmUnavailableException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractionModelHostTest {

    private fun TestScope.host(model: ExtractionModel, prompts: ExtractionPrompts? = TestPrompts.s1) =
        ExtractionModelHost(model, { prompts }, StandardTestDispatcher(testScheduler))

    @Test
    fun `a build without a runtime runs templates only`() = runTest {
        val host = host(NoExtractionModel)
        host.refresh()
        assertEquals(ModelStatus.Lite(LiteReason.NoRuntime), host.status.value)
        assertNull(host.extractor())
    }

    @Test
    fun `a missing file is lite mode until it is pushed`() = runTest {
        val model = FakeExtractionModel(availability = ModelAvailability.Missing("/models/gemma.litertlm"))
        val host = host(model)
        assertNull(host.extractor())
        assertEquals(ModelStatus.Lite(LiteReason.Missing("/models/gemma.litertlm")), host.status.value)
        assertEquals(0, model.loads)

        model.availability = ModelAvailability.Present
        assertNotNull(host.extractor())
        assertEquals(ModelStatus.Ready("GPU"), host.status.value)
    }

    @Test
    fun `valo lite, by the device check or the user, never loads the model`() = runTest {
        val model = FakeExtractionModel(availability = ModelAvailability.Off)
        val host = host(model)
        assertNull(host.extractor())
        assertEquals(ModelStatus.Lite(LiteReason.Off), host.status.value)
        assertEquals(0, model.loads)

        model.availability = ModelAvailability.Present
        assertNotNull("lite mode is looked at again on each call", host.extractor())
    }

    @Test
    fun `a file that doesn't verify, or a device that can't load it, is lite mode and never a crash`() = runTest {
        val unverified = FakeExtractionModel(loadFailure = ModelUnavailableException(LiteReason.Unverified("sha256")))
        val host = host(unverified)
        assertNull(host.extractor())
        assertEquals(ModelStatus.Lite(LiteReason.Unverified("sha256")), host.status.value)
        assertNull("a failed load isn't tried again", host.extractor())
        assertEquals(1, unverified.loads)

        val noNative = FakeExtractionModel(loadFailure = UnsatisfiedLinkError("liblitertlm_jni.so"))
        val second = host(noNative)
        assertNull(second.extractor())
        assertTrue((second.status.value as ModelStatus.Lite).reason is LiteReason.LoadFailed)

        noNative.loadFailure = null
        second.retry()
        assertNotNull(second.extractor())
    }

    @Test
    fun `no prompts means lite mode`() = runTest {
        val host = host(FakeExtractionModel(), prompts = null)
        assertNull(host.extractor())
        assertEquals(ModelStatus.Lite(LiteReason.NoPrompts), host.status.value)
    }

    @Test
    fun `unload frees the engine, and a failure while running keeps it lite`() = runTest {
        val model = FakeExtractionModel()
        val host = host(model)
        assertNotNull(host.extractor())
        assertNotNull(host.loadedExtractor())
        host.unload()
        assertEquals(1, model.engine.unloads)
        assertNull(host.loadedExtractor())
        assertEquals(ModelStatus.Unloaded, host.status.value)

        host.extractor()
        host.failedWhileRunning(IllegalStateException("GPU lost"))
        assertTrue(host.status.value.isLite)
        assertNull(host.extractor())
    }

    @Test
    fun `a model process that died is loaded again on the next call, not kept lite`() = runTest {
        val model = FakeExtractionModel()
        val host = host(model)
        assertNotNull(host.extractor())

        host.failedWhileRunning(LlmProcessDiedException())

        assertEquals(ModelStatus.Unloaded, host.status.value)
        assertNull(host.loadedExtractor())
        assertNotNull(host.extractor())
        assertEquals(2, model.loads)
        assertEquals(ModelStatus.Ready("GPU"), host.status.value)
    }

    @Test
    fun `a model process killed while idle is noticed and loaded again`() = runTest {
        val model = FakeExtractionModel()
        val host = host(model)
        assertNotNull(host.engine())

        model.engine.die() // the system killed the process for memory

        assertNull(host.loadedEngine)
        assertNull(host.loadedExtractor())
        assertNotNull(host.engine())
        assertEquals(2, model.loads)
    }

    @Test
    fun `a process that kept dying while loading is lite mode until retry, which lets it start again`() = runTest {
        val model = FakeExtractionModel(loadFailure = LlmUnavailableException("stopped 3 times", diedLoading = true))
        val host = host(model)

        assertNull(host.extractor())
        assertTrue((host.status.value as ModelStatus.Lite).reason is LiteReason.LoadFailed)

        model.loadFailure = null
        host.retry()
        assertEquals(1, model.resets)
        assertNotNull(host.extractor())
    }

    @Test
    fun `a process killed again and again while in use pauses the model, never lite mode`() = runTest {
        val model = FakeExtractionModel(loadFailure = LlmUnavailableException("stopped 3 times"))
        val host = host(model)

        assertNull(host.engine())
        assertEquals(ModelStatus.Unloaded, host.status.value)

        model.loadFailure = null
        assertNotNull("tried again on the next call, without a retry", host.engine())
        assertEquals(0, model.resets)
    }

    @Test
    fun `a failure after another caller saw the death and unloaded is no lasting failure`() = runTest {
        val model = FakeExtractionModel()
        val host = host(model)
        assertNotNull(host.engine())
        host.failedWhileRunning(LlmProcessDiedException()) // extraction saw the death first

        // The chat's turn then failed with "not loaded", not with the death itself.
        assertTrue(host.failedWhileRunning(IllegalStateException("Model not loaded")))

        assertEquals(ModelStatus.Unloaded, host.status.value)
        assertNotNull(host.engine())
    }

    @Test
    fun `a death says the model was lost until it loads again`() = runTest {
        val model = FakeExtractionModel()
        val host = host(model)
        assertNotNull(host.engine())
        assertFalse(host.modelLost)

        model.engine.die()
        assertTrue(host.modelLost)
        assertNotNull(host.engine())
        assertFalse(host.modelLost)

        assertTrue(host.failedWhileRunning(RuntimeException("wrapped", LlmProcessDiedException())))
        assertTrue(host.modelLost)
        assertNotNull(host.engine())
        assertFalse(host.modelLost)

        model.engine.die()
        model.engine.load() // the chat's engine loaded it again by itself
        assertFalse(host.modelLost)
    }

    @Test
    fun `a runtime error with the model still loaded is a real failure`() = runTest {
        val host = host(FakeExtractionModel())
        assertNotNull(host.engine())

        assertFalse(host.failedWhileRunning(IllegalStateException("GPU lost")))

        assertTrue(host.status.value.isLite)
    }

    @Test
    fun `extraction's end leaves the model to a chat question that is using it`() = runTest {
        val model = FakeExtractionModel()
        val host = host(model)
        assertNotNull(host.engine())
        val answered = CompletableDeferred<Unit>()
        val question = async { host.inUse { answered.await() } }
        runCurrent()

        host.unloadIfUnused()
        assertNotNull(host.loadedEngine)

        answered.complete(Unit)
        question.await()
        host.unloadIfUnused()
        assertNull(host.loadedEngine)
        assertEquals(1, model.engine.unloads)
    }
}

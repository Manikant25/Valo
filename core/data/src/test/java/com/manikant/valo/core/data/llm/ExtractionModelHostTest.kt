package com.manikant.valo.core.data.llm

import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
}

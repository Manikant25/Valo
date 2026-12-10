package com.manikant.valo.ai.llm.litertlm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LiteRtLlmConfigTest {

    @Test
    fun `the KV cache size is always set`() {
        assertEquals(4_000, LiteRtLlmConfig(modelPath = "/models/gemma.litertlm").maxNumTokens)
        assertThrows(IllegalArgumentException::class.java) {
            LiteRtLlmConfig(modelPath = "/models/gemma.litertlm", maxNumTokens = 0)
        }
    }

    @Test
    fun `GPU then CPU by default, with a model file per backend`() {
        val config = LiteRtLlmConfig(
            modelPath = "/models/gemma.litertlm",
            modelPaths = mapOf(LiteRtBackend.Gpu to "/models/gemma-gpu.litertlm"),
        )

        assertEquals(listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu), config.backends)
        assertEquals("/models/gemma-gpu.litertlm", config.modelPathFor(LiteRtBackend.Gpu))
        assertEquals("/models/gemma.litertlm", config.modelPathFor(LiteRtBackend.Cpu))
        assertEquals("gemma.litertlm", config.modelVersion)
    }

    @Test
    fun `backends must be a non-empty list without repeats`() {
        assertThrows(IllegalArgumentException::class.java) { LiteRtLlmConfig(modelPath = "m", backends = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            LiteRtLlmConfig(modelPath = "m", backends = listOf(LiteRtBackend.Cpu, LiteRtBackend.Cpu))
        }
    }

    @Test
    fun `speculative decoding runs on GPU only, so a CPU fallback has it off`() {
        val on = LiteRtLlmConfig(modelPath = "m", speculativeDecoding = true)
        val off = LiteRtLlmConfig(modelPath = "m")

        assertEquals(true, on.speculativeDecodingOn(LiteRtBackend.Gpu))
        assertEquals(false, on.speculativeDecodingOn(LiteRtBackend.Cpu))
        assertEquals(false, off.speculativeDecodingOn(LiteRtBackend.Gpu))
        assertEquals(false, off.speculativeDecodingOn(LiteRtBackend.Cpu))
    }
}

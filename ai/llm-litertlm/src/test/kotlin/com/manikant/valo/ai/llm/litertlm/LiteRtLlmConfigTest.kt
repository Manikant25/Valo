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
    fun `GPU then CPU by default, both on the one model file`() {
        val config = LiteRtLlmConfig(modelPath = "/models/gemma-4-E2B-it.litertlm")

        assertEquals(listOf(LiteRtBackend.Gpu, LiteRtBackend.Cpu), config.backends)
        assertEquals("/models/gemma-4-E2B-it.litertlm", config.modelPathFor(LiteRtBackend.Gpu))
        assertEquals("/models/gemma-4-E2B-it.litertlm", config.modelPathFor(LiteRtBackend.Cpu))
        assertEquals("gemma-4-E2B-it.litertlm", config.modelVersion)
    }

    @Test
    fun `a file given for one backend replaces the model file there only`() {
        val config = LiteRtLlmConfig(
            modelPath = "/models/gemma.litertlm",
            modelPaths = mapOf(LiteRtBackend.Gpu to "/checks/not-a-model.litertlm"),
        )

        assertEquals("/checks/not-a-model.litertlm", config.modelPathFor(LiteRtBackend.Gpu))
        assertEquals("/models/gemma.litertlm", config.modelPathFor(LiteRtBackend.Cpu))
    }

    @Test
    fun `backends must be a non-empty list without repeats`() {
        assertThrows(IllegalArgumentException::class.java) { LiteRtLlmConfig(modelPath = "m", backends = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            LiteRtLlmConfig(modelPath = "m", backends = listOf(LiteRtBackend.Cpu, LiteRtBackend.Cpu))
        }
    }

    @Test
    fun `speculative decoding is on by default, on GPU only, so a CPU fallback has it off`() {
        val default = LiteRtLlmConfig(modelPath = "m")
        val off = LiteRtLlmConfig(modelPath = "m", speculativeDecoding = false)

        assertEquals(true, default.speculativeDecoding)
        assertEquals(true, default.speculativeDecodingOn(LiteRtBackend.Gpu))
        assertEquals(false, default.speculativeDecodingOn(LiteRtBackend.Cpu))
        assertEquals(false, off.speculativeDecodingOn(LiteRtBackend.Gpu))
        assertEquals(false, off.speculativeDecodingOn(LiteRtBackend.Cpu))
    }

    @Test
    fun `speculative decoding needs a model that supports it, which is read only for GPU`() {
        val config = LiteRtLlmConfig(modelPath = "m")
        var reads = 0
        fun supports(answer: Boolean): () -> Boolean = {
            reads++
            answer
        }

        assertEquals(false, config.speculativeDecodingOn(LiteRtBackend.Gpu, supports(false)))
        assertEquals(true, config.speculativeDecodingOn(LiteRtBackend.Gpu, supports(true)))
        assertEquals(2, reads)

        assertEquals(false, config.speculativeDecodingOn(LiteRtBackend.Cpu, supports(true)))
        assertEquals(
            false,
            config.copy(speculativeDecoding = false).speculativeDecodingOn(LiteRtBackend.Gpu, supports(true)),
        )
        assertEquals(2, reads)
    }
}

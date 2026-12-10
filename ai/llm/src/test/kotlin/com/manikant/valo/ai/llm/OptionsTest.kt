package com.manikant.valo.ai.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OptionsTest {

    @Test
    fun `prefilling needs a system prompt`() {
        assertThrows(IllegalArgumentException::class.java) { SessionOptions(prefillSystemPrompt = true) }
        assertThrows(IllegalArgumentException::class.java) {
            SessionOptions(systemPrompt = "", prefillSystemPrompt = true)
        }
        SessionOptions(systemPrompt = "You are Valo.", prefillSystemPrompt = true)
    }

    @Test
    fun `max output tokens must be positive`() {
        assertThrows(IllegalArgumentException::class.java) { GenerationOptions(maxOutputTokens = 0) }
        assertEquals(64, GenerationOptions(maxOutputTokens = 64).maxOutputTokens)
    }

    @Test
    fun `json schema must not be blank`() {
        assertThrows(IllegalArgumentException::class.java) { GenerationOptions(jsonSchema = "  ") }
    }

    @Test
    fun `json schema turns need an output cap`() {
        val error = assertThrows(IllegalArgumentException::class.java) { GenerationOptions(jsonSchema = "{}") }
        assertTrue(error.message.orEmpty().contains("maxOutputTokens"))
        assertEquals(160, GenerationOptions(maxOutputTokens = 160, jsonSchema = "{}").maxOutputTokens)
    }

    @Test
    fun `greedy sampling picks only the top token`() {
        assertEquals(1, Sampling.Greedy.topK)
        assertEquals(0.0, Sampling.Greedy.temperature, 0.0)
    }

    @Test
    fun `sampling rejects out of range values`() {
        assertThrows(IllegalArgumentException::class.java) { Sampling(temperature = -1.0, topK = 1, topP = 1.0) }
        assertThrows(IllegalArgumentException::class.java) { Sampling(temperature = 1.0, topK = 0, topP = 1.0) }
        assertThrows(IllegalArgumentException::class.java) { Sampling(temperature = 1.0, topK = 40, topP = 0.0) }
        assertThrows(IllegalArgumentException::class.java) { Sampling(temperature = 1.0, topK = 40, topP = 1.5) }
    }
}

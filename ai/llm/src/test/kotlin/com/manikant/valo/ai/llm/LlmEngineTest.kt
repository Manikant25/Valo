package com.manikant.valo.ai.llm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class LlmEngineTest {

    @Test
    fun `one-shot generate streams the reply and closes its session`() = runTest {
        val engine = EchoEngine()
        val tokens = engine.generate("hi there").toList()

        assertEquals(listOf("hi", " ", "there"), tokens.map { it.text })
        assertEquals(1, engine.opened)
        assertEquals(1, engine.closed)
    }

    @Test
    fun `one-shot generate closes its session when the collector stops early`() = runTest {
        val engine = EchoEngine()
        val first = engine.generate("a b c").first()

        assertEquals("a", first.text)
        assertEquals(1, engine.closed)
    }

    /** Echoes the prompt back word by word. */
    private class EchoEngine : LlmEngine {
        var opened = 0
        var closed = 0

        override val capabilities =
            LlmCapabilities(constrainedJson = false, forkReusesCache = false, reportsStats = false)
        override val isLoaded = true

        override suspend fun load() = Unit
        override suspend fun unload() = Unit
        override fun close() = Unit

        override suspend fun openSession(options: SessionOptions): LlmSession {
            opened++
            return EchoSession { closed++ }
        }
    }

    private class EchoSession(private val onClose: () -> Unit) : LlmSession {
        override fun generate(prompt: String, options: GenerationOptions): Flow<Token> =
            prompt.split(Regex("(?<= )|(?= )")).filter { it.isNotEmpty() }.map(::Token).asFlow()

        override suspend fun fork(): LlmSession = EchoSession(onClose)
        override suspend fun tokenCount(): Int = 0
        override fun lastStats(): GenerationStats? = null
        override fun close() = onClose()
    }
}

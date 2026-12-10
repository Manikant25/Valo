package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.SessionOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CancellationException

class LiteRtLlmEngineTest {

    private fun engine(
        factory: FakeNativeEngineFactory = FakeNativeEngineFactory(),
        store: BackendStore = InMemoryBackendStore(),
        cancelTimeoutMillis: Long = 5_000,
    ) = LiteRtLlmEngine(
        LiteRtLlmConfig(modelPath = "model.litertlm", cancelTimeoutMillis = cancelTimeoutMillis),
        store,
        Dispatchers.IO,
        factory,
    )

    @Test
    fun `load falls back to CPU and reports the choice`() = runTest {
        val engine = engine(FakeNativeEngineFactory(failing = setOf(LiteRtBackend.Gpu)))
        engine.load()

        val choice = checkNotNull(engine.backendChoice)
        assertEquals(LiteRtBackend.Cpu, choice.backend)
        assertTrue(choice.fellBack)
        assertEquals(BackendAttempt.Outcome.Failed, choice.attempts.first().outcome)

        engine.unload()
        assertEquals(null, engine.backendChoice)
    }

    @Test
    fun `a turn streams text and leaves the session idle`() = runTest {
        val factory = FakeNativeEngineFactory()
        val engine = engine(factory).apply { load() }
        engine.openSession().use { session ->
            assertEquals("Hello there", session.generate("hi").toList().joinToString("") { it.text })
            assertEquals("Hello there", session.generate("again").toList().joinToString("") { it.text })
        }
        engine.unload()

        // A turn that ran to the end is never cancelled.
        assertEquals(listOf("c0 send", "c0 send", "c0 closed", "engine closed"), factory.log.snapshot())
    }

    @Test
    fun `unload closes open sessions and forks before the engine`() = runTest {
        val factory = FakeNativeEngineFactory()
        val engine = engine(factory).apply { load() }
        val session = engine.openSession(SessionOptions(systemPrompt = "You are Valo."))
        session.fork()
        assertEquals(2, engine.openSessionCount)

        engine.unload()

        val log = factory.log.snapshot()
        assertEquals("engine closed", log.last())
        assertTrue(log.containsAll(listOf("c0 closed", "c1 closed")))
        assertTrue(factory.engines.single().conversations.all { it.closed })
    }

    @Test
    fun `closing a session forgets it, so unload doesn't close it twice`() = runTest {
        val factory = FakeNativeEngineFactory()
        val engine = engine(factory).apply { load() }
        engine.openSession().close()
        assertEquals(0, engine.openSessionCount)

        engine.unload()

        assertEquals(listOf("c0 closed", "engine closed"), factory.log.snapshot())
    }

    @Test
    fun `unload cancels a running turn and waits for the runtime to confirm before closing`() = runTest {
        val factory = FakeNativeEngineFactory(
            conversationSetup = {
                it.autoReply = null
                it.cancelConfirmDelayMillis = 200
            },
        )
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val turn = async(Dispatchers.Default) { runCatching { session.generate("hi").toList() } }
        factory.engines.single().conversations.single().awaitStarted()

        engine.unload()

        assertEquals(
            listOf("c0 send", "c0 cancel", "c0 cancel confirmed", "c0 closed", "engine closed"),
            factory.log.snapshot(),
        )
        // The collector sees the runtime's cancel.
        assertTrue(turn.await().exceptionOrNull() is CancellationException)
    }

    @Test
    fun `a collector that stops early cancels the turn and waits for the runtime`() = runTest {
        val factory = FakeNativeEngineFactory(
            conversationSetup = {
                it.autoReply = null
                it.cancelConfirmDelayMillis = 200
            },
        )
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()

        val first = async(Dispatchers.Default) { session.generate("hi").first() }
        conversation.awaitStarted()
        conversation.emit("Hel")

        assertEquals("Hel", first.await().text)
        // first() returns only once the runtime confirmed the cancel.
        assertEquals(listOf("c0 send", "c0 cancel", "c0 cancel confirmed"), factory.log.snapshot())

        // The session is idle again.
        conversation.autoReply = listOf("OK")
        assertEquals("OK", session.generate("again").toList().single().text)
        engine.unload()
    }

    @Test
    fun `a second turn while one is running is rejected`() = runTest {
        val factory = FakeNativeEngineFactory(conversationSetup = { it.autoReply = null })
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()

        val running = async(Dispatchers.Default) { session.generate("first").toList() }
        conversation.awaitStarted()

        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { session.generate("second").toList() }
        }
        assertTrue(error.message.orEmpty().contains("still running"))
        assertThrows(IllegalStateException::class.java) { runBlocking { session.fork() } }
        assertThrows(IllegalStateException::class.java) { runBlocking { session.tokenCount() } }

        conversation.emit("done")
        conversation.finish()
        assertEquals("done", running.await().single().text)

        // Once the first turn has finished, the next one runs.
        conversation.autoReply = listOf("next")
        assertEquals("next", session.generate("second").toList().single().text)
        engine.unload()
    }

    @Test
    fun `a runtime error ends the turn and leaves the session usable`() = runTest {
        val factory = FakeNativeEngineFactory(conversationSetup = { it.autoReply = null })
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()

        val turn = async(Dispatchers.Default) { runCatching { session.generate("hi").toList() } }
        conversation.awaitStarted()
        conversation.fail(IllegalStateException("KV cache full"))

        assertEquals("KV cache full", turn.await().exceptionOrNull()?.message)
        conversation.autoReply = listOf("OK")
        assertEquals("OK", session.generate("again").toList().single().text)
        engine.unload()
    }

    @Test
    fun `if the runtime never confirms a cancel, the flow ends after the timeout`() = runTest {
        val factory = FakeNativeEngineFactory(
            conversationSetup = {
                it.autoReply = null
                it.confirmsCancel = false
            },
        )
        val engine = engine(factory, cancelTimeoutMillis = 100).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()

        val first = async(Dispatchers.Default) { session.generate("hi").first() }
        conversation.awaitStarted()
        conversation.emit("Hel")
        first.await()

        // The turn is still running as far as the runtime is concerned, so the session stays busy.
        assertThrows(IllegalStateException::class.java) {
            runBlocking { session.generate("again").toList() }
        }
        // Unload goes ahead after the timeout.
        engine.unload()
        assertTrue(conversation.closed)
    }

    @Test
    fun `fork copies the conversation off the caller's thread and is tracked`() = runTest {
        val factory = FakeNativeEngineFactory()
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        session.generate("hello").toList()

        val fork = session.fork()

        assertEquals(session.tokenCount(), fork.tokenCount())
        assertEquals(2, engine.openSessionCount)
        fork.close()
        assertEquals(1, engine.openSessionCount)
        engine.unload()
    }

    @Test
    fun `sessions can't be used after unload`() = runTest {
        val engine = engine().apply { load() }
        val session = engine.openSession()
        engine.unload()

        assertFalse(engine.isLoaded)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { session.generate("hi").toList() }
        }
        assertThrows(IllegalStateException::class.java) { runBlocking { engine.openSession() } }
        session.close() // Already closed by unload: a no-op.
    }
}

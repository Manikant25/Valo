package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.SessionCancelledException
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class LiteRtLlmEngineTest {

    private fun engine(
        factory: FakeNativeEngineFactory = FakeNativeEngineFactory(),
        store: BackendStore = InMemoryBackendStore(),
        // Far above any wait in a test, so a slow runner can't make an unload give up on a cancel.
        cancelTimeoutMillis: Long = 30_000,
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
                it.holdCancelConfirm = true
            },
        )
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()
        // The engine runs turns and unloads on real threads, and this test blocks on the fake's
        // latches, so both run off the test thread. Order comes from the latches, not from timing.
        val turn = async(Dispatchers.Default) { runCatching { session.generate("hi").toList() } }
        conversation.awaitStarted()

        val unload = async(Dispatchers.Default) { engine.unload() }
        conversation.awaitCancelRequested()

        // The runtime hasn't confirmed the cancel, so unload waits however long we give it, and
        // nothing is closed. (An engine that didn't wait would have closed within this window.)
        assertEquals(null, awaitForAWhile(unload))
        assertEquals(listOf("c0 send", "c0 cancel"), factory.log.snapshot())
        assertFalse(conversation.closed)

        conversation.confirmCancel()
        unload.await()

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
                it.holdCancelConfirm = true
            },
        )
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()

        val first = async(Dispatchers.Default) { session.generate("hi").first() }
        conversation.awaitStarted()
        conversation.emit("Hel")
        conversation.awaitCancelRequested()

        // The collector has its token, but first() waits for the runtime to stop.
        assertEquals(null, awaitForAWhile(first))
        assertEquals(listOf("c0 send", "c0 cancel"), factory.log.snapshot())

        conversation.confirmCancel()
        assertEquals("Hel", first.await().text)
        // first() returns only once the runtime confirmed the cancel.
        assertEquals(listOf("c0 send", "c0 cancel", "c0 cancel confirmed"), factory.log.snapshot())

        // The runtime is idle, but the conversation can't run another turn.
        assertEquals(SessionState.Cancelled, session.state)
        engine.unload()
    }

    @Test
    fun `the fake runtime can't undo a cancel, on the conversation or on clones made after it`() {
        val engine = FakeEngine(NativeLog()) { it.autoReply = null }
        val conversation = engine.newConversation()
        val before = conversation.clone() as FakeConversation
        val cancelledTurn = RecordingCallback()
        conversation.send("hi", GenerationOptions(), cancelledTurn)
        conversation.cancel()
        cancelledTurn.awaitError()

        fun turnOn(target: NativeConversation): Throwable? {
            val callback = RecordingCallback()
            target.send("again", GenerationOptions(), callback)
            return callback.awaitError()
        }

        val again = turnOn(conversation)
        val onClone = turnOn(conversation.clone())

        assertTrue(again is CancellationException && again.message == FakeConversation.TASK_CANCELLED)
        assertTrue(onClone is CancellationException && onClone.message == FakeConversation.TASK_CANCELLED)
        assertFalse(before.cancelled)
    }

    @Test
    fun `a cancelled session fails fast with a typed error and never reaches the runtime again`() = runTest {
        val factory = FakeNativeEngineFactory(conversationSetup = { it.autoReply = null })
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()

        val first = async(Dispatchers.Default) { session.generate("hi").first() }
        conversation.awaitStarted()
        conversation.emit("Hel")
        first.await()
        val calls = factory.log.snapshot()

        assertEquals(SessionState.Cancelled, session.state)
        assertFalse(session.isUsable)
        assertThrows(SessionCancelledException::class.java) { session.generate("again") }
        assertThrows(SessionCancelledException::class.java) { runBlocking { session.fork() } }
        assertThrows(SessionCancelledException::class.java) { runBlocking { session.tokenCount() } }
        assertEquals(null, session.lastStats())
        // No send, clone or token count reached the runtime after the cancel.
        assertEquals(calls, factory.log.snapshot())

        // Closing it still works, and frees the conversation.
        session.close()
        assertEquals(SessionState.Closed, session.state)
        assertTrue(conversation.closed)
        engine.unload()
    }

    @Test
    fun `a flow made before the cancel fails with the typed error when collected`() = runTest {
        val factory = FakeNativeEngineFactory(conversationSetup = { it.autoReply = null })
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()
        val later = session.generate("later")

        val first = async(Dispatchers.Default) { session.generate("hi").first() }
        conversation.awaitStarted()
        conversation.emit("Hel")
        first.await()

        assertThrows(SessionCancelledException::class.java) { runBlocking { later.toList() } }
        engine.unload()
    }

    @Test
    fun `after a cancelled fork, the parent and a new fork of it still work`() = runTest {
        val factory = FakeNativeEngineFactory(conversationSetup = { it.autoReply = null })
        val engine = engine(factory).apply { load() }
        val parent = engine.openSession(SessionOptions(systemPrompt = "You are Valo.", prefillSystemPrompt = true))

        // One question on a fork, cancelled half way.
        val fork = parent.fork()
        val forkConversation = factory.engines.single().conversations.last()
        val first = async(Dispatchers.Default) { fork.generate("How much on food?").first() }
        forkConversation.awaitStarted()
        forkConversation.emit("You")
        first.await()
        assertFalse(fork.isUsable)
        fork.close()

        // The next question: fork the parent again.
        assertEquals(SessionState.Ready, parent.state)
        val next = parent.fork()
        factory.engines.single().conversations.last().autoReply = listOf("₹4,200")

        assertEquals("₹4,200", next.generate("And on rent?").toList().single().text)
        assertTrue(next.isUsable)
        engine.unload()
    }

    @Test
    fun `a session is busy during a turn, ready after it and closed after close`() = runTest {
        val factory = FakeNativeEngineFactory(conversationSetup = { it.autoReply = null })
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()
        assertEquals(SessionState.Ready, session.state)

        val turn = async(Dispatchers.Default) { session.generate("hi").toList() }
        conversation.awaitStarted()
        assertEquals(SessionState.Busy, session.state)
        assertTrue(session.isUsable)
        conversation.finish()
        turn.await()

        assertEquals(SessionState.Ready, session.state)
        session.close()
        assertEquals(SessionState.Closed, session.state)
        assertFalse(session.isUsable)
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

        // The turn was cancelled, so the session is unusable whether or not the runtime confirmed.
        assertEquals(SessionState.Cancelled, session.state)
        assertThrows(SessionCancelledException::class.java) {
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

    @Test
    fun `unload waits for a close already running on another thread before closing the engine`() = runTest {
        // The app closes its parent session and unloads right after; the model's process runs
        // both at once (#162). The engine must not be freed while the parent is being freed.
        val factory = FakeNativeEngineFactory(conversationSetup = { it.holdClose = true })
        val engine = engine(factory).apply { load() }
        val parent = engine.openSession(SessionOptions(systemPrompt = "You are Valo."))
        val fork = parent.fork()
        val (parentConversation, forkConversation) = factory.engines.single().conversations
        forkConversation.releaseClose()

        val closing = async(Dispatchers.Default) { parent.close() }
        parentConversation.awaitCloseStarted()
        val unloading = async(Dispatchers.Default) { engine.unload() }

        assertEquals(null, awaitForAWhile(unloading))
        assertFalse(factory.engines.single().closed)
        parentConversation.releaseClose()
        closing.await()
        unloading.await()

        val log = factory.log.snapshot()
        assertEquals("engine closed", log.last())
        assertEquals(listOf("c0 closed", "c1 closed"), log.dropLast(1).filter { it.endsWith("closed") }.sorted())
        assertEquals(SessionState.Closed, fork.state)
        assertEquals(0, engine.openSessionCount)
    }

    @Test
    fun `a second close waits for the first to free the conversation`() = runTest {
        val factory = FakeNativeEngineFactory(conversationSetup = { it.holdClose = true })
        val engine = engine(factory).apply { load() }
        val session = engine.openSession()
        val conversation = factory.engines.single().conversations.single()

        val first = async(Dispatchers.Default) { session.close() }
        conversation.awaitCloseStarted()
        val second = async(Dispatchers.Default) { session.close() }

        assertEquals(null, awaitForAWhile(second))
        conversation.releaseClose()
        first.await()
        second.await()

        assertEquals(listOf("c0 closed"), factory.log.snapshot())
        engine.unload()
        engine.unload()
        engine.close()
        assertEquals(listOf("c0 closed", "engine closed"), factory.log.snapshot())
    }

    /**
     * Waits a little real time for [deferred]; null if it isn't done by then. A check that
     * something does NOT happen: it can't fail on a correct engine, only miss a broken one.
     */
    private suspend fun <T> awaitForAWhile(deferred: Deferred<T>): T? =
        withContext(Dispatchers.Default) { withTimeoutOrNull(NEGATIVE_WAIT_MILLIS) { deferred.await() } }

    private companion object {
        const val NEGATIVE_WAIT_MILLIS = 200L
    }

    /** Records how a native turn ended. */
    private class RecordingCallback : NativeTurnCallback {
        private val end = CompletableFuture<Throwable?>()

        override fun onText(text: String) = Unit

        override fun onDone() {
            end.complete(null)
        }

        override fun onError(error: Throwable) {
            end.complete(error)
        }

        /** The error the turn ended with, or null if it finished. */
        fun awaitError(): Throwable? = end.get(FakeConversation.AWAIT_SECONDS, TimeUnit.SECONDS)
    }
}

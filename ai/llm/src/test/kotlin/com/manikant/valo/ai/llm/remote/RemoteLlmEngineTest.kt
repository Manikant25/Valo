package com.manikant.valo.ai.llm.remote

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.SessionCancelledException
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class RemoteLlmEngineTest {

    private fun TestScope.engine(transport: LoopbackTransport, policy: RestartPolicy = policy()) =
        RemoteLlmEngine(transport, TEST_CAPABILITIES, mapOf("model" to "test.litertlm"), policy, 5.seconds)

    private fun TestScope.policy() = RestartPolicy(timeSource = testScheduler.timeSource)

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit): T {
        try {
            block()
        } catch (e: Throwable) {
            if (e is T) return e
            throw AssertionError("Expected ${T::class.simpleName}, got $e", e)
        }
        fail("Expected ${T::class.simpleName}")
        error("unreachable")
    }

    @Test
    fun `loads in the process and streams a turn with its stats`() = runTest {
        val transport = LoopbackTransport(this)
        val engine = engine(transport)

        engine.load()
        val session = engine.openSession(SessionOptions(systemPrompt = "rules", prefillSystemPrompt = true))
        val text = session.generate("how much fuel").toList().joinToString("") { it.text }

        assertTrue(engine.isLoaded)
        assertEquals("CPU", engine.backend)
        assertEquals("how much fuel ", text)
        assertEquals(1, session.lastStats()?.decodeTokens)
        assertEquals(SessionState.Ready, session.state)
        assertEquals(mapOf("model" to "test.litertlm"), transport.process?.engine?.params)
    }

    @Test
    fun `forks and token counts run in the process`() = runTest {
        val transport = LoopbackTransport(this)
        val engine = engine(transport).apply { load() }
        val parent = engine.openSession()

        val fork = parent.fork()
        fork.generate("a b").toList()

        assertEquals(FakeEngine.TOKENS_PER_TURN, fork.tokenCount())
        assertEquals(0, parent.tokenCount())
        assertEquals(2, transport.process?.engine?.openSessions)
    }

    @Test
    fun `a collector that stops early cancels the turn and the session`() = runTest {
        val transport = LoopbackTransport(this).apply { turnDelayMillis = 100 }
        val engine = engine(transport).apply { load() }
        val session = engine.openSession()

        assertEquals("one ", session.generate("one two three").first().text)
        advanceUntilIdle()

        assertEquals(SessionState.Cancelled, session.state)
        assertTrue(transport.requests.any { it is LlmRequest.Cancel })
        assertEquals(SessionState.Cancelled, transport.process?.engine?.sessions?.single()?.state)
        assertThrows<SessionCancelledException> { session.generate("again") }
    }

    @Test
    fun `a second operation while a turn runs is rejected without a round trip`() = runTest {
        val transport = LoopbackTransport(this).apply { turnDelayMillis = 100 }
        val engine = engine(transport).apply { load() }
        val session = engine.openSession()
        val turn = launch { session.generate("a b c").toList() }
        runCurrent()

        assertEquals(SessionState.Busy, session.state)
        val sent = transport.requests.size
        assertThrows<IllegalStateException> { session.tokenCount() }
        assertEquals(sent, transport.requests.size)
        turn.join()
    }

    @Test
    fun `runtime errors come back as the in-process engine's exceptions`() = runTest {
        val transport = LoopbackTransport(this)
        val engine = engine(transport).apply { load() }
        val session = engine.openSession()

        val error = assertThrows<IllegalStateException> { session.generate("fail").toList() }
        assertEquals("Runtime failed", error.message)
        assertEquals(SessionState.Ready, session.state)

        assertThrows<UnsupportedOperationException> { session.generate("unsupported").toList() }
        val plain = engine.openSession()
        // Checked on this side, as the in-process engine does, before anything is sent.
        assertThrows<IllegalStateException> {
            plain.generate("x", GenerationOptions(maxOutputTokens = 5, jsonSchema = "{}"))
        }
    }

    @Test
    fun `a death mid-turn fails the turn and unloads, without restarting the process`() = runTest {
        val transport = LoopbackTransport(this).apply { turnDelayMillis = 100 }
        val engine = engine(transport).apply { load() }
        val session = engine.openSession()
        val turn = async { runCatching { session.generate("a b c d").toList() } }
        advanceTimeBy(150)

        transport.kill()

        assertTrue(turn.await().exceptionOrNull() is LlmProcessDiedException)
        assertFalse(engine.isLoaded)
        assertEquals(SessionState.Closed, session.state)
        assertFalse(session.isUsable)
        assertEquals(1, transport.closes) // unbound, so the system doesn't start it again
        assertEquals(1, transport.connects)
        assertThrows<LlmProcessDiedException> { session.generate("x") }
        assertThrows<LlmProcessDiedException> { engine.openSession() }
        assertNull(session.lastStats())
    }

    @Test
    fun `calls waiting for a reply fail at once when the process dies`() = runTest {
        val transport = LoopbackTransport(this).apply { turnDelayMillis = 1_000 }
        val engine = engine(transport).apply { load() }
        val parent = engine.openSession()
        val fork = async { runCatching { parent.fork() } }
        runCurrent()

        transport.kill()

        assertTrue(fork.await().exceptionOrNull() is LlmProcessDiedException)
    }

    @Test
    fun `the next load starts a new process after a death`() = runTest {
        val transport = LoopbackTransport(this)
        val engine = engine(transport).apply { load() }
        transport.kill() // killed for memory while idle

        assertThrows<LlmProcessDiedException> { engine.openSession() }
        val started = testScheduler.currentTime
        engine.load()

        assertEquals(1_000, testScheduler.currentTime - started) // the policy's first backoff
        assertEquals(2, transport.connects)
        assertEquals("ok ", engine.openSession().generate("ok").toList().single().text)
    }

    @Test
    fun `a process that dies while loading is started again in the same load`() = runTest {
        val transport = LoopbackTransport(this).apply { crashingLoads = 1 }
        val engine = engine(transport)

        engine.load()

        assertTrue(engine.isLoaded)
        assertEquals(2, transport.connects)
    }

    @Test
    fun `a model that crashes every load stops being started`() = runTest {
        val transport = LoopbackTransport(this).apply { crashingLoads = Int.MAX_VALUE }
        val engine = engine(transport)

        assertThrows<LlmUnavailableException> { engine.load() }
        assertEquals(3, transport.connects)
        assertThrows<LlmUnavailableException> { engine.load() }
        assertEquals(3, transport.connects)

        transport.crashingLoads = 0
        engine.resetRestarts()
        engine.load()
        assertTrue(engine.isLoaded)
    }

    @Test
    fun `a model that keeps dying while loading can't start`() = runTest {
        val transport = LoopbackTransport(this).apply { crashingLoads = Int.MAX_VALUE }
        val engine = engine(transport)

        assertTrue(assertThrows<LlmUnavailableException> { engine.load() }.diedLoading)
    }

    @Test
    fun `kills while the model is in use stop the restarts only for a while`() = runTest {
        val transport = LoopbackTransport(this)
        val engine = engine(transport)
        repeat(3) {
            engine.load()
            transport.kill() // killed for memory while loaded
        }

        val error = assertThrows<LlmUnavailableException> { engine.load() }

        assertFalse(error.diedLoading)
        advanceTimeBy(11.minutes.inWholeMilliseconds)
        engine.load()
        assertTrue(engine.isLoaded)
    }

    @Test
    fun `deaths age out of the restart window`() = runTest {
        val transport = LoopbackTransport(this).apply { crashingLoads = Int.MAX_VALUE }
        val engine = engine(transport)
        assertThrows<LlmUnavailableException> { engine.load() }

        advanceTimeBy(11.minutes.inWholeMilliseconds)
        transport.crashingLoads = 0
        engine.load()

        assertTrue(engine.isLoaded)
    }

    @Test
    fun `a load the runtime refuses is no death and frees the process`() = runTest {
        val transport = LoopbackTransport(this).apply {
            loadError = LlmLoadException(RemoteError.MODEL_MISSING, "no file")
        }
        val engine = engine(transport)

        val error = assertThrows<LlmLoadException> { engine.load() }

        assertEquals(RemoteError.MODEL_MISSING, error.error)
        assertEquals(1, transport.closes)
        engine.load()
        assertEquals(2, transport.connects)
        assertEquals(0, testScheduler.currentTime) // no backoff: nothing died
    }

    @Test
    fun `unload frees the model, closes its sessions and disconnects`() = runTest {
        val transport = LoopbackTransport(this)
        val engine = engine(transport).apply { load() }
        val session = engine.openSession()
        val processEngine = checkNotNull(transport.process?.engine)

        engine.unload()

        assertFalse(engine.isLoaded)
        assertFalse(processEngine.isLoaded)
        assertEquals(SessionState.Closed, session.state)
        assertEquals(1, transport.closes)
        // A plain unload is not a death: callers get the usual "not loaded".
        val error = assertThrows<IllegalStateException> { engine.openSession() }
        assertFalse(error is LlmProcessDiedException)
        assertThrows<IllegalStateException> { session.generate("x") }
    }

    @Test
    fun `a crash during an unload we asked for doesn't count towards the restart limit`() = runTest {
        val transport = LoopbackTransport(this).apply { crashOnUnload = true }
        val policy = policy()
        val engine = engine(transport, policy).apply { load() }

        engine.unload()

        assertFalse(engine.isLoaded)
        assertEquals(0, policy.recentDeaths)
        // A plain "not loaded", not a death, and the next load starts at once.
        val error = assertThrows<IllegalStateException> { engine.openSession() }
        assertFalse(error is LlmProcessDiedException)
        transport.crashOnUnload = false
        engine.load()
        assertEquals(0, testScheduler.currentTime)
        assertEquals(2, transport.connects)
    }

    @Test
    fun `unload gives up waiting on a process that doesn't answer`() = runTest {
        val transport = LoopbackTransport(this).apply { hangOnUnload = true }
        val engine = engine(transport).apply { load() }

        engine.unload()

        assertEquals(5_000, testScheduler.currentTime)
        assertEquals(1, transport.closes)
    }

    @Test
    fun `a fork the caller gave up on is closed in the process`() = runTest {
        val transport = LoopbackTransport(this).apply { turnDelayMillis = 1_000 }
        val engine = engine(transport).apply { load() }
        val parent = engine.openSession()
        val fork = launch { parent.fork() }
        runCurrent()

        fork.cancel()
        advanceUntilIdle()

        assertEquals(SessionState.Ready, parent.state)
        assertEquals(1, transport.process?.engine?.openSessions)
    }

    private fun TestScope.advanceTimeBy(millis: Long) = testScheduler.advanceTimeBy(millis)
}

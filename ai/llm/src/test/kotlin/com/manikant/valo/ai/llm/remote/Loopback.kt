package com.manikant.valo.ai.llm.remote

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionCancelledException
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.ai.llm.Token
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope

val TEST_CAPABILITIES = LlmCapabilities(constrainedJson = true, forkReusesCache = true, reportsStats = true)

/**
 * The model's process in memory: each [connect] starts a new [LlmServer] on a fresh [FakeEngine],
 * as a new process would. [kill] ends the current one the way the system would: no more replies,
 * and the death reported to the client.
 */
class LoopbackTransport(private val test: TestScope) : LlmTransport {
    /** How many of the next loads crash the process (a native crash in GPU init). */
    var crashingLoads = 0

    /** Thrown by the next load instead of loading. */
    var loadError: Exception? = null

    /** The process never answers an unload. */
    var hangOnUnload = false

    /** The process crashes while it unloads (#162: a native crash freeing the engine). */
    var crashOnUnload = false

    /** Each turn's reply, as pieces; a turn waits [turnDelayMillis] before each piece. */
    var reply: (String) -> List<String> = { prompt -> prompt.split(" ").map { "$it " } }
    var turnDelayMillis = 0L

    var connects = 0
        private set
    var closes = 0
        private set
    val requests = mutableListOf<LlmRequest>()

    var process: Process? = null
        private set

    inner class Process(val listener: LlmConnectionListener) : LlmConnection {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        var engine: FakeEngine? = null
        var alive = true
        var closed = false

        private val server = LlmServer(scope, ::load, StandardTestDispatcher(test.testScheduler)) {
            if (alive) listener.onReply(it)
        }

        private suspend fun load(params: Map<String, String>): LoadedEngine {
            loadError?.let {
                loadError = null
                throw it
            }
            if (crashingLoads > 0) {
                crashingLoads--
                kill()
                delay(Long.MAX_VALUE)
            }
            val engine = FakeEngine(this@LoopbackTransport, params).also { engine = it }
            engine.load()
            return LoadedEngine(engine, "CPU")
        }

        override fun send(request: LlmRequest) {
            if (!alive) throw LlmProcessDiedException()
            requests += request
            if (request is LlmRequest.Unload && hangOnUnload) return
            if (request is LlmRequest.Unload && crashOnUnload) {
                kill()
                return
            }
            server.handle(request)
        }

        override fun close() {
            if (!closed) closes++
            closed = true
        }

        fun kill() {
            if (!alive) return
            alive = false
            scope.cancel()
            listener.onDeath("killed")
        }
    }

    override suspend fun connect(listener: LlmConnectionListener): LlmConnection {
        connects++
        return Process(listener).also { process = it }
    }

    /** The current process dies (the system killed it, or the runtime crashed). */
    fun kill() = checkNotNull(process).kill()
}

/** An engine that echoes prompts in pieces, with the session rules LiteRT-LM has. */
class FakeEngine(private val transport: LoopbackTransport, val params: Map<String, String>) : LlmEngine {
    override val capabilities = TEST_CAPABILITIES
    override var isLoaded = false
    val sessions = mutableListOf<FakeSession>()
    val openSessions: Int get() = sessions.count { it.state != SessionState.Closed }

    override suspend fun load() {
        isLoaded = true
    }

    override suspend fun unload() {
        sessions.forEach { it.close() }
        isLoaded = false
    }

    override fun close() = Unit

    override suspend fun openSession(options: SessionOptions): LlmSession {
        check(isLoaded) { "Model not loaded" }
        return FakeSession(options).also { sessions += it }
    }

    inner class FakeSession(val options: SessionOptions) : LlmSession {
        override var state = SessionState.Ready
        var turns = 0

        override fun generate(prompt: String, options: GenerationOptions): Flow<Token> = flow {
            if (prompt == "unsupported") throw UnsupportedOperationException("Not on this runtime")
            if (state == SessionState.Cancelled) throw SessionCancelledException()
            check(state == SessionState.Ready) { "Session is $state" }
            if (prompt == "fail") throw IllegalStateException("Runtime failed")
            state = SessionState.Busy
            try {
                transport.reply(prompt).forEach {
                    delay(transport.turnDelayMillis)
                    emit(Token(it))
                }
                turns++
                state = SessionState.Ready
            } catch (e: CancellationException) {
                state = SessionState.Cancelled
                throw e
            }
        }

        override suspend fun fork(): LlmSession {
            delay(transport.turnDelayMillis)
            if (state == SessionState.Cancelled) throw SessionCancelledException()
            return FakeSession(options).also { sessions += it }
        }

        override suspend fun tokenCount(): Int = turns * TOKENS_PER_TURN

        override fun lastStats(): GenerationStats = GenerationStats(1, turns, 1.0, 1.0, 1.0)

        override fun close() {
            state = SessionState.Closed
        }
    }

    companion object {
        const val TOKENS_PER_TURN = 10
    }
}

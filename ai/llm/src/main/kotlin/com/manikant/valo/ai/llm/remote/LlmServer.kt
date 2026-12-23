package com.manikant.valo.ai.llm.remote

import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.ModelIntegrityException
import com.manikant.valo.ai.llm.SessionCancelledException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Loads the runtime's engine from [LlmRequest.Load]'s params, in the model's process. */
fun interface EngineLoader {
    /**
     * Creates and loads the engine. Throw [LlmLoadException] for a missing file or no backend; a
     * [ModelIntegrityException] is reported as [RemoteError.MODEL_UNVERIFIED].
     */
    suspend fun load(params: Map<String, String>): LoadedEngine
}

/** A loaded engine and the backend it runs on (`GPU`, `CPU`). */
class LoadedEngine(val engine: LlmEngine, val backend: String)

/**
 * The model's process side of the protocol: runs [LlmRequest]s on one [LlmEngine] and sends a
 * final [LlmReply] for every call it got (but [LlmRequest.Cancel]). Each call runs in its own
 * coroutine in [scope], so a turn streams while a cancel or close for it comes in. Sessions are
 * known by the ids the client gave them.
 *
 * Nothing here is Android: the service in `:llm` feeds it requests from a Messenger, and tests run
 * it in memory behind a [RemoteLlmEngine].
 *
 * @param io where blocking calls (closing a session or the engine) run.
 */
class LlmServer(
    private val scope: CoroutineScope,
    private val loader: EngineLoader,
    private val io: CoroutineDispatcher,
    private val reply: (LlmReply) -> Unit,
) {
    private val lifecycle = Mutex()

    @Volatile
    private var loaded: LoadedEngine? = null

    private val sessions = ConcurrentHashMap<Long, LlmSession>()

    /** Sessions closed before their open or fork finished: closed as soon as they exist. */
    private val closedEarly = ConcurrentHashMap.newKeySet<Long>()
    private val calls = ConcurrentHashMap<Long, Job>()

    /** Handles one request; returns at once, the reply comes later. */
    fun handle(request: LlmRequest) {
        if (request is LlmRequest.Cancel) {
            calls[request.callId]?.cancel()
        } else {
            run(request) { answer(request) }
        }
    }

    private suspend fun answer(request: LlmRequest): LlmReply = when (request) {
        is LlmRequest.Load -> load(request)

        is LlmRequest.Unload -> {
            unload()
            LlmReply.Done(request.callId)
        }

        is LlmRequest.OpenSession -> {
            val engine = checkNotNull(loaded) { "Model not loaded" }.engine
            adopt(request.sessionId, engine.openSession(request.options))
            LlmReply.Done(request.callId)
        }

        is LlmRequest.Fork -> {
            adopt(request.newSessionId, session(request.sessionId).fork())
            LlmReply.Done(request.callId)
        }

        is LlmRequest.Generate -> generate(request)

        is LlmRequest.TokenCount -> LlmReply.Count(request.callId, session(request.sessionId).tokenCount())

        is LlmRequest.CloseSession -> {
            closeSession(request.sessionId)
            LlmReply.Done(request.callId)
        }

        is LlmRequest.Cancel -> error("A cancel has no reply")
    }

    /** The process is going away: stop every call, close every session and free the model. */
    fun shutdown() {
        scope.cancel()
        runBlocking { unload() }
    }

    private suspend fun load(request: LlmRequest.Load): LlmReply = lifecycle.withLock {
        val current = loaded ?: loader.load(request.params).also { loaded = it }
        LlmReply.Loaded(request.callId, current.backend)
    }

    private suspend fun unload() = lifecycle.withLock {
        val current = loaded ?: return@withLock
        loaded = null
        closedEarly.clear()
        withContext(NonCancellable + io) {
            sessions.values.forEach { it.close() }
            sessions.clear()
            current.engine.unload()
        }
    }

    private suspend fun generate(request: LlmRequest.Generate): LlmReply {
        val session = session(request.sessionId)
        session.generate(request.prompt, request.options).collect { reply(LlmReply.Text(request.callId, it.text)) }
        return LlmReply.Finished(request.callId, session.lastStats())
    }

    private suspend fun adopt(id: Long, session: LlmSession) {
        if (closedEarly.remove(id)) {
            withContext(io) { session.close() }
        } else {
            sessions[id] = session
        }
    }

    private suspend fun closeSession(id: Long) {
        val session = sessions.remove(id)
        if (session == null) {
            closedEarly += id
        } else {
            withContext(io) { session.close() }
        }
    }

    private fun session(id: Long): LlmSession = checkNotNull(sessions[id]) { "Session is closed" }

    /** Runs [block] as call [request]'s coroutine and sends its reply, or the error it ended with. */
    @Suppress("TooGenericExceptionCaught") // Any runtime error goes back to the caller, never ends the process.
    private fun run(request: LlmRequest, block: suspend () -> LlmReply) {
        val id = request.callId
        // Started once registered, so a call that ends at once can't leave its job behind.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val result = try {
                block()
            } catch (e: CancellationException) {
                // Our own cancel (the client gave up on the turn) or the runtime's "Task
                // cancelled": either way the conversation can't run turns any more.
                if (!currentCoroutineContext().isActive) {
                    reply(failed(id, RemoteError.SESSION_CANCELLED, e))
                    throw e
                }
                failed(id, RemoteError.SESSION_CANCELLED, e)
            } catch (e: Exception) {
                failed(id, kindOf(e), e)
            } finally {
                calls.remove(id)
            }
            reply(result)
        }
        calls[id] = job
        job.start()
    }
}

private fun failed(id: Long, error: RemoteError, cause: Throwable) =
    LlmReply.Failed(id, error, cause.message ?: cause::class.simpleName.orEmpty())

private fun kindOf(error: Exception): RemoteError = when (error) {
    is LlmLoadException -> error.error
    is ModelIntegrityException -> RemoteError.MODEL_UNVERIFIED
    is SessionCancelledException -> RemoteError.SESSION_CANCELLED
    is IllegalStateException -> RemoteError.ILLEGAL_STATE
    is IllegalArgumentException -> RemoteError.ILLEGAL_ARGUMENT
    is UnsupportedOperationException -> RemoteError.UNSUPPORTED
    else -> RemoteError.RUNTIME
}

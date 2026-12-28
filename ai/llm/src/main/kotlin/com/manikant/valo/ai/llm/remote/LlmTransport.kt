package com.manikant.valo.ai.llm.remote

import com.manikant.valo.ai.llm.SessionCancelledException

/**
 * The link from the app to the model's process: on Android a bound service in `:llm` reached over
 * a Messenger; in tests an in-memory loopback or a scripted fake. [RemoteLlmEngine] runs the
 * protocol over it and never sees Android types.
 */
fun interface LlmTransport {
    /**
     * Starts the model's process if needed and connects to it. Suspends until connected; throws
     * [LlmUnavailableException] if it can't. [listener] gets every reply on this connection and,
     * at most once, its death; nothing after [LlmConnection.close].
     */
    suspend fun connect(listener: LlmConnectionListener): LlmConnection
}

/** Called from the transport's own thread. Must not block. */
interface LlmConnectionListener {
    fun onReply(reply: LlmReply)

    /** The process ended or the link broke ([reason] is for logs; it never carries user text). */
    fun onDeath(reason: String)
}

/** One connection to the model's process. */
interface LlmConnection {
    /** Sends [request]; throws [LlmProcessDiedException] if the process is already gone. */
    fun send(request: LlmRequest)

    /**
     * Disconnects. The process may then stop, freeing the model's memory; on Android a dead
     * service isn't restarted once it is unbound, so a crashing model can't loop. Safe to call twice.
     */
    fun close()
}

/**
 * The model's process ended while it was in use: a native crash, or the system killed it for
 * memory. The app itself is fine. The call that got this failed; the engine is unloaded and the
 * next [com.manikant.valo.ai.llm.LlmEngine.load] starts the process again, within
 * [RestartPolicy]'s limit. Not a coroutine `CancellationException`.
 */
class LlmProcessDiedException(message: String = "The model's process stopped") : IllegalStateException(message)

/**
 * The model's process can't be used: it couldn't be started, or it died too often in a short
 * time ([RestartPolicy]) and won't be started again until [RemoteLlmEngine.resetRestarts] or
 * until those deaths are older than the policy's window.
 *
 * @property diedLoading the process kept dying while it loaded the model, before it ever answered:
 *   the model can't start on this device (a crash in init), not a passing kill for memory.
 */
class LlmUnavailableException(message: String, cause: Throwable? = null, val diedLoading: Boolean = false) :
    IllegalStateException(message, cause)

/** A load in the model's process failed: [error] says why (missing, unverified, no backend). */
class LlmLoadException(val error: RemoteError, message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/** The runtime in the model's process failed a call with an error of no other kind. */
class LlmRuntimeException(message: String) : RuntimeException(message)

/** The exception the in-process engine would have thrown for this failure. */
internal fun LlmReply.Failed.toException(): Exception = when (error) {
    RemoteError.ILLEGAL_STATE -> IllegalStateException(message)
    RemoteError.ILLEGAL_ARGUMENT -> IllegalArgumentException(message)
    RemoteError.UNSUPPORTED -> UnsupportedOperationException(message)
    RemoteError.SESSION_CANCELLED -> SessionCancelledException(message)
    RemoteError.MODEL_MISSING, RemoteError.MODEL_UNVERIFIED, RemoteError.LOAD_FAILED -> LlmLoadException(error, message)
    RemoteError.RUNTIME -> LlmRuntimeException(message)
}

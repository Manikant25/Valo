package com.manikant.valo.ai.llm.remote

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.SessionOptions

/**
 * What the app sends to the model's process (PROJECT.md §4; APP_SPEC "LLM in a separate process").
 * Every request but [Cancel] gets exactly one final [LlmReply] with the same [callId], unless the
 * process dies first; a [Generate] gets [LlmReply.Text] pieces before it. Session ids are chosen
 * by the client, so a fork or open whose caller gave up can be closed before its reply arrives.
 */
sealed interface LlmRequest {
    val callId: Long

    /** Loads the model; [params] say which file and how (the runtime's own config, as text). */
    data class Load(override val callId: Long, val params: Map<String, String>) : LlmRequest

    /** Frees the model and closes every session. */
    data class Unload(override val callId: Long) : LlmRequest

    data class OpenSession(override val callId: Long, val sessionId: Long, val options: SessionOptions) : LlmRequest

    data class Fork(override val callId: Long, val sessionId: Long, val newSessionId: Long) : LlmRequest

    data class Generate(
        override val callId: Long,
        val sessionId: Long,
        val prompt: String,
        val options: GenerationOptions,
    ) : LlmRequest

    data class TokenCount(override val callId: Long, val sessionId: Long) : LlmRequest

    /** Closes a session (cancelling its running turn); also one whose open or fork is still running. */
    data class CloseSession(override val callId: Long, val sessionId: Long) : LlmRequest

    /** Stops the running call [callId] (a turn). Gets no reply of its own. */
    data class Cancel(override val callId: Long) : LlmRequest
}

/** What the model's process sends back. All but [Text] end their call. */
sealed interface LlmReply {
    val callId: Long

    /** A piece of a [LlmRequest.Generate] reply. */
    data class Text(override val callId: Long, val text: String) : LlmReply

    /** The model is loaded on [backend] (`GPU`, `CPU`). */
    data class Loaded(override val callId: Long, val backend: String) : LlmReply

    /** A turn ended; [stats] as [com.manikant.valo.ai.llm.LlmSession.lastStats] gives them after it. */
    data class Finished(override val callId: Long, val stats: GenerationStats?) : LlmReply

    data class Count(override val callId: Long, val value: Int) : LlmReply

    /** Done, with nothing to return (unload, open, fork, close). */
    data class Done(override val callId: Long) : LlmReply

    data class Failed(override val callId: Long, val error: RemoteError, val message: String) : LlmReply
}

/** The kind of error a call failed with, so the client can throw what the in-process engine would. */
enum class RemoteError {
    /** [IllegalStateException]: not loaded, a session busy or closed. */
    ILLEGAL_STATE,

    /** [IllegalArgumentException]. */
    ILLEGAL_ARGUMENT,

    /** [UnsupportedOperationException]: e.g. a JSON schema on a runtime without constrained decoding. */
    UNSUPPORTED,

    /** The session can't run turns any more ([com.manikant.valo.ai.llm.SessionCancelledException]). */
    SESSION_CANCELLED,

    /** Load: the model file isn't there. */
    MODEL_MISSING,

    /** Load: the file isn't the expected one (size or SHA-256). */
    MODEL_UNVERIFIED,

    /** Load: no backend could load it. */
    LOAD_FAILED,

    /** Anything else the runtime threw. */
    RUNTIME,
}

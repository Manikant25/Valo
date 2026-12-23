package com.manikant.valo.ai.llm

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * A local language model runtime (PROJECT.md §4): LiteRT-LM on Android today, llama.cpp or an iOS
 * runtime later. Implementations keep their own types out of this API, so prompt building,
 * tool-call parsing and the evals don't care which runtime runs the model.
 *
 * Lifecycle: [load] once (slow, seconds), open any number of [LlmSession]s, [unload] or [close]
 * to free the model's memory. Calls that need a loaded model throw [IllegalStateException] before
 * [load] and after [unload].
 */
interface LlmEngine : AutoCloseable {

    /** What this runtime can do; callers pick a code path from it (e.g. parse-and-retry vs grammar). */
    val capabilities: LlmCapabilities

    val isLoaded: Boolean

    /** Loads the model into memory. Safe to call again while loaded (it does nothing). */
    suspend fun load()

    /** Frees the model. Sessions opened before this become unusable. */
    suspend fun unload()

    /**
     * Opens a conversation. With [SessionOptions.prefillSystemPrompt] the system prompt is run
     * through the model now, so the first question only pays for its own tokens; [LlmSession.fork]
     * then reuses that work for every new question (PROJECT.md §8, "reuse the KV cache").
     */
    suspend fun openSession(options: SessionOptions = SessionOptions()): LlmSession

    /** One-shot generation in a fresh session that is closed when the flow completes. */
    fun generate(prompt: String, options: GenerationOptions = GenerationOptions()): Flow<Token> = flow {
        openSession().use { session -> emitAll(session.generate(prompt, options)) }
    }

    /** Same as [unload], for `use {}` blocks. */
    override fun close()
}

/**
 * One conversation with the model. Each [generate] call is a turn; the history is kept.
 *
 * **A cancelled turn ends the session.** When a turn's collector stops before the reply is
 * complete (the user taps stop, a timeout, `first()`), the runtime may not run that conversation
 * again: in LiteRT-LM 0.20.1 every later turn on it, and on any fork made from it, fails at once
 * with `Task cancelled`. So the session moves to [SessionState.Cancelled], and [generate], [fork]
 * and [tokenCount] throw [SessionCancelledException] without calling the runtime. Close it.
 *
 * The pattern callers follow, so a cancel costs one question and not the conversation:
 * 1. Open one long-lived parent session with the system prompt
 *    ([SessionOptions.prefillSystemPrompt]) and never run turns on it.
 * 2. [fork] the parent for each question and run the turn on the fork. A follow-up question can
 *    continue on the same fork.
 * 3. If a turn on a fork is cancelled ([isUsable] is false), close that fork and fork the parent
 *    again. The parent, its other forks and other sessions are not affected. To keep earlier
 *    turns, replay the recent ones on the new fork.

 * Forks are not free on LiteRT-LM 0.20.1 (#161): making one takes seconds, and
 * every fork of a parent shares its KV cache, so after a few forks have run, the first turn on a
 * new fork waits seconds before its first token. Where the first token matters (the chat), open a
 * fresh session per question instead, ahead of time; see `LocalModelEngine`.
 *
 * One operation runs at a time: a [generate], [fork] or [tokenCount] while another is running
 * throws [IllegalStateException]. Calls on a closed session throw [IllegalStateException] too.
 */
interface LlmSession : AutoCloseable {

    /** Whether this session can take another operation; see [isUsable]. */
    val state: SessionState

    /**
     * True while the session is [SessionState.Ready] or [SessionState.Busy] (usable once the
     * running operation ends). False once it is cancelled or closed: drop it and fork again.
     */
    val isUsable: Boolean get() = state == SessionState.Ready || state == SessionState.Busy

    /**
     * Streams the model's reply to [prompt] as it is decoded. Cancelling the collector stops
     * generation and makes the session [SessionState.Cancelled]. Throws
     * [UnsupportedOperationException] for [GenerationOptions.jsonSchema] if the runtime can't
     * constrain output, [IllegalStateException] if this session wasn't opened with
     * [SessionOptions.constrainedOutput], and [SessionCancelledException] if an earlier turn was
     * cancelled.
     */
    fun generate(prompt: String, options: GenerationOptions = GenerationOptions()): Flow<Token>

    /**
     * A copy of this session, including what the model has already read (its KV cache). Copying
     * the cache can take a while, so it runs off the caller's thread. Throws
     * [SessionCancelledException] on a cancelled session: a copy of it can't run turns either.
     */
    suspend fun fork(): LlmSession

    /**
     * How many tokens this session's context holds: the system prompt, every turn and every
     * reply. Lets a caller keep a conversation inside the context window, e.g. by starting a new
     * session with only the recent turns when it nears the limit. Throws
     * [SessionCancelledException] on a cancelled session.
     */
    suspend fun tokenCount(): Int

    /** Runtime-reported numbers for the last finished turn, or null if the runtime has none. */
    fun lastStats(): GenerationStats?
}

/** Where an [LlmSession] is in its life. */
enum class SessionState {
    /** Ready for a turn, a fork or a token count. */
    Ready,

    /** An operation is running; another one is rejected until it ends. */
    Busy,

    /** A turn was cancelled, so the session can't be used again. Close it and fork the parent again. */
    Cancelled,

    /** Closed, or its engine was unloaded. */
    Closed,
}

/**
 * Thrown by [LlmSession.generate], [LlmSession.fork] and [LlmSession.tokenCount] on a session
 * whose turn was cancelled ([SessionState.Cancelled]), before the runtime is called. Not a
 * coroutine `CancellationException`: the caller's coroutine was not cancelled, its session is gone.
 */
class SessionCancelledException(
    message: String = "A turn on this session was cancelled, so it can't be used again. " +
        "Close it and fork the parent session again.",
) : IllegalStateException(message)

/** A piece of streamed output: one or more tokens' worth of text, in order. */
@JvmInline
value class Token(val text: String)

/** Features that differ between runtimes. */
data class LlmCapabilities(
    /** Output can be forced to match a JSON Schema (grammar-constrained decoding). */
    val constrainedJson: Boolean,
    /** [LlmSession.fork] copies the KV cache instead of re-reading the history. */
    val forkReusesCache: Boolean,
    /** [LlmSession.lastStats] returns runtime-measured numbers. */
    val reportsStats: Boolean,
)

/** Numbers the runtime measured for one turn. Times are milliseconds. */
data class GenerationStats(
    val prefillTokens: Int,
    val decodeTokens: Int,
    val timeToFirstTokenMs: Double,
    val prefillTokensPerSecond: Double,
    val decodeTokensPerSecond: Double,
)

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

/** One conversation with the model. Each [generate] call is a turn; the history is kept. */
interface LlmSession : AutoCloseable {

    /**
     * Streams the model's reply to [prompt] as it is decoded. Cancelling the collector stops
     * generation. Throws [UnsupportedOperationException] for [GenerationOptions.jsonSchema] if the
     * runtime can't constrain output, and [IllegalStateException] if this session wasn't opened
     * with [SessionOptions.constrainedOutput].
     */
    fun generate(prompt: String, options: GenerationOptions = GenerationOptions()): Flow<Token>

    /**
     * A copy of this session, including what the model has already read (its KV cache). Copying
     * the cache can take a while, so it runs off the caller's thread.
     */
    suspend fun fork(): LlmSession

    /**
     * How many tokens this session's context holds: the system prompt, every turn and every
     * reply. Lets a caller keep a conversation inside the context window, e.g. by starting a new
     * session with only the recent turns when it nears the limit.
     */
    suspend fun tokenCount(): Int

    /** Runtime-reported numbers for the last finished turn, or null if the runtime has none. */
    fun lastStats(): GenerationStats?
}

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

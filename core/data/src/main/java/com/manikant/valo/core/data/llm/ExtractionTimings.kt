package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.GenerationStats

/** How one message's extraction ended. */
enum class ExtractionOutcome(val key: String) {
    /** The reply was the schema's JSON. */
    PARSED("parsed"),

    /** A reply came, but not the schema's JSON. */
    INVALID("invalid"),

    /** The turn didn't finish within the extractor's timeout. */
    TIMEOUT("timeout"),

    /** Stopped before it ended: a chat question took the model, or the caller cancelled. */
    CANCELLED("cancelled"),

    /** The runtime failed. */
    ERROR("error"),
}

/**
 * Where one message's extraction time went (#298), as [OnDeviceLlmExtractor] saw it. The parts run
 * one after another; anything not in them is the rest of [totalMs].
 */
data class ExtractionTimings(
    /** Opening the parent session (reading the system prompt in) on this message's path; 0 when it was open. */
    val parentOpenMs: Long,
    /** Which fork of its parent this message ran on, 1 for the first: forks of one parent get slower (#161). */
    val forkIndex: Int,
    /** Making this message's fork of the parent. */
    val forkMs: Long,
    /** From sending the turn to its first piece of reply; null when none came. */
    val firstTokenMs: Long?,
    /** From sending the turn to its last piece of reply, or to the timeout. */
    val turnMs: Long,
    /** Pieces of reply streamed. */
    val pieces: Int,
    /** What the runtime measured for the turn; null when it reports nothing (its counters are off). */
    val stats: GenerationStats?,
    /** Reading the reply's JSON. */
    val parseMs: Long,
    /** Closing the fork. */
    val closeMs: Long,
    val totalMs: Long,
    /** The user turn's length: the message, its sender and any examples. */
    val promptChars: Int,
    /** Same-sender examples in the turn. */
    val examples: Int,
    val replyChars: Int,
    val outcome: ExtractionOutcome,
) {
    /** The runtime's prefill time: its prefill tokens over its prefill rate. */
    val prefillMs: Double?
        get() = stats?.takeIf { it.prefillTokensPerSecond > 0 }
            ?.let { it.prefillTokens / it.prefillTokensPerSecond * MILLIS_PER_SECOND }

    /**
     * The message's times as flat numbers, for a perf row and its summary's percentiles. A part
     * that didn't run is left out (no first token, no runtime counters), so its percentiles count
     * only the messages that had it.
     */
    fun breakdown(): Map<String, Number> = buildMap {
        put("total_ms", totalMs)
        put("parent_open_ms", parentOpenMs)
        put("fork_ms", forkMs)
        put("fork_index", forkIndex)
        put("turn_ms", turnMs)
        firstTokenMs?.let {
            put("ttft_ms", it)
            put("decode_ms", turnMs - it)
        }
        prefillMs?.let { prefill ->
            put("prefill_ms", Math.round(prefill))
            // Time to first token the runtime's prefill doesn't explain: the constraint set up for
            // the turn, the fork's own setup, waiting for the runtime.
            firstTokenMs?.let { put("before_prefill_ms", (it - Math.round(prefill)).coerceAtLeast(0)) }
        }
        stats?.let {
            put("prefill_tokens", it.prefillTokens)
            put("decode_tokens", it.decodeTokens)
            val rate = it.decodeTokensPerSecond
            if (rate > 0) put("decode_tok_s", Math.round(rate * TENTHS) / TENTHS)
        }
        put("parse_ms", parseMs)
        put("close_ms", closeMs)
        put("prompt_chars", promptChars)
        put("examples", examples)
        put("reply_chars", replyChars)
        put("pieces", pieces)
        put("other_ms", (totalMs - parentOpenMs - forkMs - turnMs - parseMs - closeMs).coerceAtLeast(0))
    }

    private companion object {
        const val MILLIS_PER_SECOND = 1_000.0
        const val TENTHS = 10.0
    }
}

/** Gets every message's [ExtractionTimings] when its extraction ends, however it ended. */
fun interface ExtractionTimingSink {
    fun extraction(timings: ExtractionTimings)

    companion object {
        val NONE = ExtractionTimingSink { }
    }
}

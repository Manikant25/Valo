package com.manikant.valo.spikes.llmbench

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmSession
import kotlinx.serialization.Serializable

/** Wall-clock and runtime-reported numbers for one model turn. Times are milliseconds. */
@Serializable
data class TurnMeasure(
    val label: String,
    /** From sending the prompt to the first streamed text. Includes prefill. */
    val ttftMs: Double,
    val totalMs: Double,
    val chunks: Int,
    /** Decode speed from wall clock: tokens after the first one, over the time after the first one. */
    val decodeTokensPerSecond: Double,
    val runtimePrefillTokens: Int?,
    val runtimeDecodeTokens: Int?,
    /** LiteRT-LM reports this per conversation, not per turn: on a fork it includes earlier work. */
    val runtimeTtftMs: Double?,
    val runtimePrefillTokensPerSecond: Double?,
    val runtimeDecodeTokensPerSecond: Double?,
    val output: String,
)

/** Runs one turn on [session], timing the stream. */
suspend fun measureTurn(
    label: String,
    session: LlmSession,
    prompt: String,
    options: GenerationOptions = GenerationOptions(),
): TurnMeasure {
    val start = System.nanoTime()
    var first = -1L
    var chunks = 0
    val text = StringBuilder()
    session.generate(prompt, options).collect { token ->
        if (first < 0) first = System.nanoTime()
        chunks++
        text.append(token.text)
    }
    val end = System.nanoTime()
    val stats = session.lastStats()
    val decodeTokens = stats?.decodeTokens ?: chunks
    val afterFirstMs = if (first < 0) 0.0 else (end - first) / NANOS_PER_MS
    return TurnMeasure(
        label = label,
        ttftMs = if (first < 0) (end - start) / NANOS_PER_MS else (first - start) / NANOS_PER_MS,
        totalMs = (end - start) / NANOS_PER_MS,
        chunks = chunks,
        decodeTokensPerSecond = Stats.perSecond((decodeTokens - 1).coerceAtLeast(0), afterFirstMs),
        runtimePrefillTokens = stats?.prefillTokens,
        runtimeDecodeTokens = stats?.decodeTokens,
        runtimeTtftMs = stats?.timeToFirstTokenMs,
        runtimePrefillTokensPerSecond = stats?.prefillTokensPerSecond,
        runtimeDecodeTokensPerSecond = stats?.decodeTokensPerSecond,
        output = text.toString(),
    )
}

/** Milliseconds taken by [block]. */
inline fun timeMs(block: () -> Unit): Double {
    val start = System.nanoTime()
    block()
    return (System.nanoTime() - start) / NANOS_PER_MS
}

const val NANOS_PER_MS = 1_000_000.0

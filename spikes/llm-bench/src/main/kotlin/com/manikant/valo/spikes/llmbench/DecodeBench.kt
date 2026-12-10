package com.manikant.valo.spikes.llmbench

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.SessionOptions
import kotlinx.serialization.Serializable

@Serializable
data class DecodeRunResult(
    val loadMs: Double,
    /** The long answer in a new session: system prompt and question read together, then decode. */
    val fresh: TurnMeasure,
    /** The same answer on a fork of a session whose system prompt was read up front (as the llm suite). */
    val forked: TurnMeasure,
    /** Errors per turn, so a turn that fails (e.g. with speculative decoding) doesn't hide the others. */
    val errors: List<String>,
)

/**
 * Decode speed only, for comparing runtime switches such as speculative decoding. Each turn is
 * measured on its own so one failing turn still leaves the other's numbers.
 */
class DecodeBench(private val assets: BenchAssets, private val memory: MemoryProbe, private val log: (String) -> Unit) {

    suspend fun run(engine: LlmEngine): DecodeRunResult {
        val loadMs = timeMs { engine.load() }
        memory.snapshot("after_load")
        val errors = mutableListOf<String>()
        val options = SessionOptions(systemPrompt = assets.assistantSystemPrompt)

        val fresh = runCatching {
            engine.openSession(options).use { measureTurn("decode_fresh", it, assets.decodePrompt, longAnswer) }
        }.getOrElse { failed("decode_fresh", it, errors) }
        log("fresh: ${fresh.decodeTokensPerSecond.toInt()} tok/s, ${fresh.chunks} chunks")

        val forked = runCatching {
            engine.openSession(options.copy(prefillSystemPrompt = true)).use { base ->
                base.fork().use { measureTurn("decode_forked", it, assets.decodePrompt, longAnswer) }
            }
        }.getOrElse { failed("decode_forked", it, errors) }
        log("forked: ${forked.decodeTokensPerSecond.toInt()} tok/s, ${forked.chunks} chunks")
        memory.snapshot("after_decode")

        engine.unload()
        return DecodeRunResult(loadMs, fresh, forked, errors)
    }

    private fun failed(label: String, error: Throwable, errors: MutableList<String>): TurnMeasure {
        val message = "$label: ${error.javaClass.simpleName}: ${error.message}"
        errors += message
        log(message)
        return TurnMeasure(
            label = label, ttftMs = 0.0, totalMs = 0.0, chunks = 0, decodeTokensPerSecond = 0.0,
            runtimePrefillTokens = null, runtimeDecodeTokens = null, runtimeTtftMs = null,
            runtimePrefillTokensPerSecond = null, runtimeDecodeTokensPerSecond = null,
            output = "ERROR: $message",
        )
    }

    private companion object {
        val longAnswer = GenerationOptions(maxOutputTokens = 256)
    }
}

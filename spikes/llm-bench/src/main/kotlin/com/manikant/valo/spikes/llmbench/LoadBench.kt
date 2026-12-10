package com.manikant.valo.spikes.llmbench

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import kotlinx.serialization.Serializable

@Serializable
data class LoadRunResult(
    val loadMs: Double,
    /** A one-word turn right after loading: GPU programs and caches finish setting up here. */
    val firstTurn: TurnMeasure,
)

/**
 * Load time only: load the model, run one tiny turn, unload. Run with `freshCache` to measure a
 * cold start (the runtime's cache dir emptied first) and without it for a warm one.
 */
class LoadBench(private val memory: MemoryProbe, private val log: (String) -> Unit) {

    suspend fun run(engine: LlmEngine): LoadRunResult {
        val loadMs = timeMs { engine.load() }
        memory.snapshot("after_load")
        log("loaded in ${loadMs.toInt()} ms")
        val first = engine.openSession().use {
            measureTurn("first_turn", it, "Say OK.", GenerationOptions(maxOutputTokens = 8))
        }
        log("first turn ${first.totalMs.toInt()} ms")
        engine.unload()
        return LoadRunResult(loadMs, first)
    }
}

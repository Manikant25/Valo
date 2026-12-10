package com.manikant.valo.spikes.llmbench

import android.content.Context
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.SessionOptions
import kotlinx.serialization.Serializable

@Serializable
data class QuestionMeasure(val question: String, val toolCall: TurnMeasure, val answer: TurnMeasure)

@Serializable
data class BatteryRunResult(
    val loadMs: Double,
    val prefixPrefillMs: Double,
    val before: BatterySample,
    val after: BatterySample,
    val questions: List<QuestionMeasure>,
) {
    val wallMs: Long get() = after.elapsedMs - before.elapsedMs
}

/**
 * Battery over 20 questions, each the way the assistant would run it (PROJECT.md §4): a fork of
 * the prefilled system prompt, the question (the model picks a tool), then a canned tool result
 * (the model writes the answer). Battery and CPU counters are read before and after.
 *
 * Over USB the phone is powered, so the fuel gauge mostly shows charging; the run script also
 * resets `batterystats` and reads its power estimate for this app (see scripts/run_bench.sh).
 */
class BatteryBench(
    private val context: Context,
    private val assets: BenchAssets,
    private val memory: MemoryProbe,
    private val log: (String) -> Unit,
) {

    suspend fun run(engine: LlmEngine): BatteryRunResult {
        val loadMs = timeMs { engine.load() }
        val prefixStart = System.nanoTime()
        val prefix = engine.openSession(
            SessionOptions(systemPrompt = assets.assistantSystemPrompt, prefillSystemPrompt = true),
        )
        val prefixMs = (System.nanoTime() - prefixStart) / NANOS_PER_MS
        memory.snapshot("after_prefix")

        val before = BatterySample.read(context)
        val questions = prefix.use { base ->
            assets.questions.mapIndexed { i, question ->
                base.fork().use { session ->
                    val tool = measureTurn("q${i}_tool", session, question, toolCall)
                    val answer = measureTurn("q${i}_answer", session, assets.toolResult, answer)
                    log("q$i ttft ${tool.ttftMs.toInt()} ms, answer ${answer.totalMs.toInt()} ms")
                    QuestionMeasure(question, tool, answer)
                }
            }
        }
        val after = BatterySample.read(context)
        memory.snapshot("after_questions")
        engine.unload()
        return BatteryRunResult(loadMs, prefixMs, before, after, questions)
    }

    private companion object {
        val toolCall = GenerationOptions(maxOutputTokens = 64)
        val answer = GenerationOptions(maxOutputTokens = 160)
    }
}

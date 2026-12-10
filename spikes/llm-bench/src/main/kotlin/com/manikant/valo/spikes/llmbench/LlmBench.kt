package com.manikant.valo.spikes.llmbench

import android.content.Context
import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmConfig
import com.manikant.valo.ai.llm.litertlm.LiteRtLlmEngine
import com.manikant.valo.ai.llm.litertlm.liteRtCacheDir
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/** Prompts and messages shipped as assets (all synthetic). */
class BenchAssets(private val appContext: Context) {
    private fun read(name: String) = appContext.assets.open(name).bufferedReader().use { it.readText() }

    val assistantSystemPrompt = read("assistant_system_prompt.txt").trim()
    val extractionSystemPrompt = read("extraction_system_prompt.txt").trim()
    val extractionSchema = read("extraction_schema.json")
    private val questionsJson = Json.parseToJsonElement(read("questions.json")).jsonObject
    val questions: List<String> = questionsJson.getValue("questions").jsonArray.map { it.jsonPrimitive.content }
    val decodePrompt: String = questionsJson.getValue("decode").jsonPrimitive.content
    val toolResult: String = questionsJson.getValue("tool_result").jsonPrimitive.content
    val extractionMessages: List<JsonObject> = read("extraction_messages.jsonl").lines()
        .filter { it.isNotBlank() }
        .map { Json.parseToJsonElement(it).jsonObject }
}

@Serializable
data class ExtractionMeasure(
    val messageId: String,
    val constrained: Boolean,
    val turn: TurnMeasure,
    val score: ExtractionScore.Result,
)

@Serializable
data class LlmRunResult(
    val loadMs: Double,
    val warmupMs: Double,
    /** Full assistant prompt (system + question) read from scratch: the no-cache worst case. */
    val coldPrompt: TurnMeasure,
    /** Time to read the system prompt once into a session that later questions fork from. */
    val prefixPrefillMs: Double,
    /** Questions on a fork of the prefilled session: only the question's tokens are read. */
    val warmPrompts: List<TurnMeasure>,
    /** A long answer on a fork of the prefilled session, for decode speed. */
    val decode: TurnMeasure,
    val extractions: List<ExtractionMeasure>,
)

/**
 * The LLM suite: load, a warm-up turn, TTFT on the ~1,200-token assistant prompt (cold and with
 * the system prompt prefilled), decode speed, and extraction of a few synthetic SMS with and
 * without the JSON Schema.
 */
class LlmBench(private val assets: BenchAssets, private val memory: MemoryProbe, private val log: (String) -> Unit) {

    suspend fun run(engine: LlmEngine): LlmRunResult {
        val loadMs = timeMs { engine.load() }
        memory.snapshot("after_load")
        log("loaded in ${loadMs.toInt()} ms")

        val warmupMs = engine.openSession().use { measureTurn("warmup", it, "Say OK.", short).totalMs }

        val cold = engine.openSession(SessionOptions(systemPrompt = assets.assistantSystemPrompt)).use {
            measureTurn("cold_prompt", it, assets.questions.first(), toolCall)
        }
        memory.snapshot("after_cold_prompt")
        log("cold TTFT ${cold.ttftMs.toInt()} ms, prefill tokens ${cold.runtimePrefillTokens}")

        val prefixStart = System.nanoTime()
        val prefix = engine.openSession(
            SessionOptions(systemPrompt = assets.assistantSystemPrompt, prefillSystemPrompt = true),
        )
        val prefixMs = (System.nanoTime() - prefixStart) / NANOS_PER_MS
        val (warm, decode) = prefix.use { base ->
            val warm = assets.questions.take(WARM_QUESTIONS).mapIndexed { i, question ->
                base.fork().use { measureTurn("warm_prompt_$i", it, question, toolCall) }
            }
            log("warm TTFT ${warm.map { it.ttftMs.toInt() }} ms")
            warm to base.fork().use { measureTurn("decode", it, assets.decodePrompt, longAnswer) }
        }
        memory.snapshot("after_decode")
        log("decode ${decode.decodeTokensPerSecond.toInt()} tok/s")

        val extractions = extract(engine, constrained = true) + extract(engine, constrained = false)
        memory.snapshot("after_extraction")
        engine.unload()
        return LlmRunResult(loadMs, warmupMs, cold, prefixMs, warm, decode, extractions)
    }

    private suspend fun extract(engine: LlmEngine, constrained: Boolean): List<ExtractionMeasure> {
        val options = SessionOptions(
            systemPrompt = assets.extractionSystemPrompt,
            prefillSystemPrompt = true,
            constrainedOutput = constrained,
        )
        val generation = GenerationOptions(
            maxOutputTokens = EXTRACTION_MAX_TOKENS,
            jsonSchema = if (constrained) assets.extractionSchema else null,
        )
        return engine.openSession(options).use { base ->
            assets.extractionMessages.map { message ->
                val id = message.getValue("id").jsonPrimitive.content
                val text = "Message: " + message.getValue("text").jsonPrimitive.content
                val turn = runCatching { base.fork().use { measureTurn("extract_$id", it, text, generation) } }
                    .getOrElse { error -> failedTurn("extract_$id", error) }
                val score = ExtractionScore.score(turn.output, message.getValue("truth").jsonObject)
                log("extract $id constrained=$constrained ${turn.totalMs.toInt()} ms ${score.fieldsCorrect}/9")
                ExtractionMeasure(id, constrained, turn, score)
            }
        }
    }

    private fun failedTurn(label: String, error: Throwable) = TurnMeasure(
        label = label, ttftMs = 0.0, totalMs = 0.0, chunks = 0, decodeTokensPerSecond = 0.0,
        runtimePrefillTokens = null, runtimeDecodeTokens = null, runtimeTtftMs = null,
        runtimePrefillTokensPerSecond = null, runtimeDecodeTokensPerSecond = null,
        output = "ERROR: ${error.javaClass.simpleName}: ${error.message}",
    )

    companion object {
        private const val WARM_QUESTIONS = 3
        private const val EXTRACTION_MAX_TOKENS = 160
        val short = GenerationOptions(maxOutputTokens = 8)
        val toolCall = GenerationOptions(maxOutputTokens = 64)
        val longAnswer = GenerationOptions(maxOutputTokens = 256)

        fun engineFor(
            context: Context,
            modelFile: File,
            backend: LiteRtBackend,
            speculativeDecoding: Boolean = false,
        ): LlmEngine = LiteRtLlmEngine(
            LiteRtLlmConfig(
                modelPath = modelFile.absolutePath,
                // Only the backend asked for: a run measures that backend or fails, never falls back.
                backends = listOf(backend),
                maxNumTokens = MAX_NUM_TOKENS,
                cacheDir = liteRtCacheDir(context).absolutePath,
                collectStats = true,
                speculativeDecoding = speculativeDecoding,
            ),
        )

        /** Assistant prompt (~1,200) + a two-turn answer + headroom. */
        private const val MAX_NUM_TOKENS = 4096
    }
}

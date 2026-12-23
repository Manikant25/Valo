package com.manikant.valo.toolscli

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.domain.ingest.llm.ExtractionJson
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.ExtractionTurn
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.llm.LlmExtractor
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.time.Duration.Companion.seconds

/**
 * The ingest pipeline's [LlmExtractor] on llama-server, for the LLM-value report: what
 * `:core:data`'s `OnDeviceLlmExtractor` does on the phone, on the same GGUF. The S1 system prompt
 * and JSON Schema the app packages (`evals/spikes/prompts`), read in once on a parent session;
 * each message on a fork of it, with the shared [ExtractionTurn], grammar-constrained, at most
 * [MAX_OUTPUT_TOKENS] tokens; a reply that isn't the schema's JSON is no answer.
 */
internal class ServerExtractor(private val engine: LlamaServerEngine, prompts: File) : LlmExtractor {

    private val system = File(prompts, "extraction_system.txt").readText().trim()
    private val schema = File(prompts, "extraction_schema.json").readText()
    private var parent: LlmSession? = null

    /** How long the last [extract] took, in ms. */
    var lastWallMs: Long? = null
        private set

    override suspend fun extract(request: ExtractionRequest): LlmExtraction? {
        if (!engine.isLoaded) engine.load()
        val session = parent ?: engine.openSession(
            SessionOptions(systemPrompt = system, prefillSystemPrompt = true, constrainedOutput = true),
        ).also { parent = it }
        val fork = session.fork()
        val started = System.nanoTime()
        try {
            val options = GenerationOptions(maxOutputTokens = MAX_OUTPUT_TOKENS, jsonSchema = schema)
            val reply = withTimeoutOrNull(TIMEOUT) {
                val text = StringBuilder()
                fork.generate(ExtractionTurn.of(request), options).collect { text.append(it.text) }
                text.toString()
            }
            return reply?.let(ExtractionJson::parse)
        } finally {
            lastWallMs = (System.nanoTime() - started) / NANOS_PER_MS
            fork.close()
        }
    }

    private companion object {
        /** As `OnDeviceLlmExtractor.DEFAULT_MAX_OUTPUT_TOKENS`. */
        const val MAX_OUTPUT_TOKENS = 160
        val TIMEOUT = 45.seconds
        const val NANOS_PER_MS = 1_000_000L
    }
}

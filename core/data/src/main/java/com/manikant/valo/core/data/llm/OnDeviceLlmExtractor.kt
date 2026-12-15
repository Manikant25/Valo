package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.llm.LlmExtractor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The ingest pipeline's [LlmExtractor] on an on-device [LlmEngine] (Gemma 4 E2B on LiteRT-LM,
 * Gate G1): the S1 extraction prompt, grammar-constrained to its JSON Schema.
 *
 * - **One parent session** holds the system prompt, read in once ([SessionOptions.prefillSystemPrompt]);
 *   no turn ever runs on it. Each message runs on a [LlmSession.fork] of it, which is closed after
 *   the answer, so a cancelled or timed-out turn costs that message only (#81).
 * - **Bounded.** [maxOutputTokens] caps the constrained reply and [timeout] the whole turn; a
 *   reply that doesn't finish in time is no answer (`null`), as is one that isn't the schema's JSON.
 * - **Examples.** Verified messages from the same sender go into the turn ahead of the message,
 *   with their answers, as few-shot examples (PROJECT §8).
 *
 * Runtime errors (the engine was unloaded, the native side failed) are thrown, not turned into
 * "no answer", so the caller can stop and fall back to templates only. One message at a time.
 */
class OnDeviceLlmExtractor(
    private val engine: LlmEngine,
    private val prompts: ExtractionPrompts,
    private val ioDispatcher: CoroutineDispatcher,
    private val timeout: Duration = DEFAULT_TIMEOUT,
    private val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS,
) : LlmExtractor,
    AutoCloseable {

    private val lock = Mutex()
    private var parent: LlmSession? = null

    override suspend fun extract(request: ExtractionRequest): LlmExtraction? = lock.withLock {
        val fork = parent().fork()
        try {
            val options = GenerationOptions(maxOutputTokens = maxOutputTokens, jsonSchema = prompts.schema)
            val reply = withTimeoutOrNull(timeout) {
                val text = StringBuilder()
                fork.generate(turn(request), options).collect { text.append(it.text) }
                text.toString()
            }
            reply?.let(ExtractionJson::parse)
        } finally {
            // Closing waits for a cancelled turn to stop; never on the caller's thread, never skipped.
            withContext(NonCancellable + ioDispatcher) { fork.close() }
        }
    }

    /** Closes the parent session. The engine stays loaded; its owner unloads it. */
    override fun close() {
        parent?.close()
        parent = null
    }

    /** The parent session, opened again if it was closed (e.g. the engine reloaded). */
    private suspend fun parent(): LlmSession {
        parent?.takeIf { it.isUsable }?.let { return it }
        parent?.let { withContext(ioDispatcher) { it.close() } }
        return engine.openSession(
            SessionOptions(systemPrompt = prompts.system, prefillSystemPrompt = true, constrainedOutput = true),
        ).also { parent = it }
    }

    companion object {
        /** What the S1 bench gave one constrained extraction (18/18 parsed on the Fold4). */
        const val DEFAULT_MAX_OUTPUT_TOKENS = 160

        /**
         * One turn on the Fold4 takes about a second on GPU and several on CPU (#62); a turn still
         * running after this is stuck, not slow.
         */
        val DEFAULT_TIMEOUT = 45.seconds

        /** The user turn: as in the S1 eval (`evals/spikes/extraction.py`), after any same-sender examples. */
        fun turn(request: ExtractionRequest): String = buildString {
            val message = request.message
            val channel = if (message.sourceType == SourceType.NOTIFICATION) "notification" else "sms"
            if (request.examples.isNotEmpty()) {
                append("Earlier messages from this sender, with their correct answers:\n\n")
                request.examples.forEach { example ->
                    append("Message:\n").append(example.text).append('\n')
                    append("Answer: ").append(ExtractionJson.print(example.answer)).append("\n\n")
                }
                append("Now the new message.\n")
            }
            append("Sender: ").append(message.sender).append('\n')
            append("Channel: ").append(channel).append('\n')
            append("Message:\n").append(message.body)
        }
    }
}

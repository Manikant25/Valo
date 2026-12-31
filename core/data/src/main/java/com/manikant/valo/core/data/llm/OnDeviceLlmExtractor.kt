package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.domain.ingest.llm.ExtractionJson
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.ExtractionTurn
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import com.manikant.valo.domain.ingest.llm.LlmExtractor
import kotlinx.coroutines.CancellationException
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
 * - **Timed.** Each message's parts (parent open, fork, first token, the runtime's prefill and
 *   decode, parse, close) go to [timings] when it ends, however it ended (#298).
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
    /** Hears each message's [ExtractionTimings] (#298): perf runs, never the app's logs. */
    private val timings: ExtractionTimingSink = ExtractionTimingSink.NONE,
    private val nanoTime: () -> Long = System::nanoTime,
) : LlmExtractor,
    AutoCloseable {

    private val lock = Mutex()
    private var parent: LlmSession? = null

    /** Forks made of [parent] since it opened: #161 saw each new fork of one parent start slower. */
    private var forks = 0

    override suspend fun extract(request: ExtractionRequest): LlmExtraction? = lock.withLock {
        val prompt = ExtractionTurn.of(request)
        val clock = MessageClock(nanoTime, prompt.length, request.examples.size)
        var fork: LlmSession? = null
        try {
            val parent = clock.part({ clock.parentOpenMs = it }) { parent() }
            fork = clock.part({ clock.forkMs = it }) { parent.fork() }
            clock.forkIndex = ++forks
            val options = GenerationOptions(maxOutputTokens = maxOutputTokens, jsonSchema = prompts.schema)
            val turn = fork
            val reply = clock.part({ clock.turnMs = it }) {
                withTimeoutOrNull(timeout) {
                    val text = StringBuilder()
                    turn.generate(prompt, options).collect { piece ->
                        clock.piece()
                        text.append(piece.text)
                    }
                    text.toString()
                }
            }
            if (reply == null) {
                clock.outcome = ExtractionOutcome.TIMEOUT
                return@withLock null
            }
            clock.stats = turn.lastStats()
            clock.replyChars = reply.length
            clock.part({ clock.parseMs = it }) { ExtractionJson.parse(reply) }.also {
                clock.outcome = if (it == null) ExtractionOutcome.INVALID else ExtractionOutcome.PARSED
            }
        } catch (e: CancellationException) {
            clock.outcome = ExtractionOutcome.CANCELLED
            throw e
        } finally {
            // Closing waits for a cancelled turn to stop; never on the caller's thread, never skipped.
            // The times are given in here too: back on a cancelled caller, nothing after this runs.
            withContext(NonCancellable + ioDispatcher) {
                fork?.let { open -> clock.part({ clock.closeMs = it }) { open.close() } }
                timings.extraction(clock.finish())
            }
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
        forks = 0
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
    }
}

/** One message's parts as [OnDeviceLlmExtractor.extract] goes through them. */
private class MessageClock(private val nanoTime: () -> Long, private val promptChars: Int, private val examples: Int) {
    private val started = nanoTime()
    private var turnStarted = 0L
    var parentOpenMs = 0L
    var forkMs = 0L
    var forkIndex = 0
    var firstTokenMs: Long? = null
    var turnMs = 0L
    var pieces = 0
    var stats: GenerationStats? = null
    var parseMs = 0L
    var closeMs = 0L
    var replyChars = 0
    var outcome = ExtractionOutcome.ERROR

    /** Runs [block], giving its time to [record] however it ends. */
    inline fun <T> part(record: (Long) -> Unit, block: () -> T): T {
        val start = nanoTime()
        turnStarted = start
        try {
            return block()
        } finally {
            record(millis(nanoTime() - start))
        }
    }

    /** A piece of the reply came; the first one is the turn's first token. */
    fun piece() {
        if (pieces++ == 0) firstTokenMs = millis(nanoTime() - turnStarted)
    }

    fun finish() = ExtractionTimings(
        parentOpenMs = parentOpenMs,
        forkIndex = forkIndex,
        forkMs = forkMs,
        firstTokenMs = firstTokenMs,
        turnMs = turnMs,
        pieces = pieces,
        stats = stats,
        parseMs = parseMs,
        closeMs = closeMs,
        totalMs = millis(nanoTime() - started),
        promptChars = promptChars,
        examples = examples,
        replyChars = replyChars,
        outcome = outcome,
    )

    private fun millis(nanos: Long) = nanos / NANOS_PER_MILLI

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

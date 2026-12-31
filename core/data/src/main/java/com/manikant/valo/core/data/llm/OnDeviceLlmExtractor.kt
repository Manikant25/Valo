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
 * - **One session for a few messages.** A session is opened with the system prompt read in
 *   ([SessionOptions.prefillSystemPrompt]), which takes ~2.7 s on the Fold4, and then reads up to
 *   [messagesPerSession] messages as turns one after another, so that cost is paid once for them
 *   (#298). Each later message sees the earlier ones and their answers; the extraction evals
 *   check that this doesn't carry values across. A cancelled, timed-out or failed turn closes
 *   the session, so it costs that message only (#81), and the next message opens a new one.
 *   Forks of one long-lived parent were tried first: every fork after the second waited ~3 s
 *   more for its first token (#298, as #161 found for the chat).
 * - **Bounded.** [maxOutputTokens] caps the constrained reply and [timeout] the whole turn; a
 *   reply that doesn't finish in time is no answer (`null`), as is one that isn't the schema's JSON.
 * - **Examples.** Verified messages from the same sender go into the turn ahead of the message,
 *   with their answers, as few-shot examples (PROJECT §8).
 * - **Timed.** Each message's parts (session open, first token, the runtime's prefill and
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
    /** Messages read on one session before a fresh one opens; 1 opens one per message. */
    private val messagesPerSession: Int = DEFAULT_MESSAGES_PER_SESSION,
    /** Hears each message's [ExtractionTimings] (#298): perf runs, never the app's logs. */
    private val timings: ExtractionTimingSink = ExtractionTimingSink.NONE,
    private val nanoTime: () -> Long = System::nanoTime,
) : LlmExtractor,
    AutoCloseable {

    init {
        require(messagesPerSession >= 1) { "messagesPerSession must be at least 1" }
    }

    private val lock = Mutex()

    /** The session the next message runs on, how many messages it has read and their length in characters. */
    private var session: LlmSession? = null
    private var turns = 0
    private var turnChars = 0

    override suspend fun extract(request: ExtractionRequest): LlmExtraction? = lock.withLock {
        val prompt = ExtractionTurn.of(request)
        val clock = MessageClock(nanoTime, prompt.length, request.examples.size)
        var done = false
        try {
            val turn = clock.part({ clock.sessionOpenMs = it }) { session(prompt.length) }
            clock.sessionTurn = ++turns
            val options = GenerationOptions(maxOutputTokens = maxOutputTokens, jsonSchema = prompts.schema)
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
            done = true
            turnChars += prompt.length + reply.length
            clock.stats = turn.lastStats()
            clock.replyChars = reply.length
            clock.part({ clock.parseMs = it }) { ExtractionJson.parse(reply) }.also {
                clock.outcome = if (it == null) ExtractionOutcome.INVALID else ExtractionOutcome.PARSED
            }
        } catch (e: CancellationException) {
            clock.outcome = ExtractionOutcome.CANCELLED
            throw e
        } finally {
            // A turn that didn't finish leaves its session unusable, and a full one is done: close it.
            // Closing waits for a cancelled turn to stop; never on the caller's thread, never skipped.
            // The times are given in here too: back on a cancelled caller, nothing after this runs.
            withContext(NonCancellable + ioDispatcher) {
                if (!done || turns >= messagesPerSession) clock.part({ clock.closeMs = it }) { closeSession() }
                timings.extraction(clock.finish())
            }
        }
    }

    /** Closes the session kept for the next messages. The engine stays loaded; its owner unloads it. */
    override fun close() = closeSession()

    /**
     * The session for a message of [promptChars]: the open one while it has room for it (fewer than
     * [messagesPerSession] messages, and its turns well inside the context), else a new one.
     */
    private suspend fun session(promptChars: Int): LlmSession {
        val fits = turnChars + promptChars + REPLY_CHARS <= MAX_TURN_CHARS
        session?.takeIf { it.isUsable && turns < messagesPerSession && fits }?.let { return it }
        withContext(ioDispatcher) { closeSession() }
        return engine.openSession(
            SessionOptions(systemPrompt = prompts.system, prefillSystemPrompt = true, constrainedOutput = true),
        ).also { session = it }
    }

    private fun closeSession() {
        session?.close()
        session = null
        turns = 0
        turnChars = 0
    }

    companion object {
        /** What the S1 bench gave one constrained extraction (18/18 parsed on the Fold4). */
        const val DEFAULT_MAX_OUTPUT_TOKENS = 160

        /**
         * From the session-size evals (#298, 300 messages): 1, 3, 5 and 8 per session got 39%, 50%,
         * 56% and 57% of transactions exactly right, none carried a value over from the message
         * before; 5 keeps most of the gain at well under half the context 8 needed.
         */
        const val DEFAULT_MESSAGES_PER_SESSION = 5

        /**
         * The turns' characters a session takes before a fresh one opens: about 2,500 tokens next
         * to the system prompt's ~550, inside the 4,000-token context, so long messages with
         * same-sender examples roll over early instead of running out of room.
         */
        const val MAX_TURN_CHARS = 9_000

        /** Room kept for the reply to the next message: a constrained answer is ~200 characters. */
        private const val REPLY_CHARS = 400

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
    var sessionOpenMs = 0L
    var sessionTurn = 0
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
        sessionOpenMs = sessionOpenMs,
        sessionTurn = sessionTurn,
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

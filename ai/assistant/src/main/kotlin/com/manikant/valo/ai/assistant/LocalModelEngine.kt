package com.manikant.valo.ai.assistant

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.domain.tools.PeriodCheck
import com.manikant.valo.domain.tools.PeriodParser
import com.manikant.valo.domain.tools.PeriodVerdict
import com.manikant.valo.domain.tools.ToolExecutor
import com.manikant.valo.domain.tools.ToolLedger
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The assistant on the local model (PROJECT §8 job 2): its own tool loop over [LlmEngine].
 *
 * For each question: take a session that already holds the fixed system prompt, send the
 * question's message, and read the reply with [ToolCallParser]. Where the
 * runtime supports it, a reply that picks a tool is grammar-constrained to [ReplySchema] (a tool
 * call, or `{"answer": …}` when no data is needed), as Gate G1 measured tool calling; the answer
 * after a tool result is free text, streamed.
 * - A **tool call** runs on the [ToolExecutor] and its result goes back to the model. At most
 *   [maxToolCalls] per question; the last result tells the model to answer, and another call
 *   after it fails the question.
 * - **Invalid arguments** go back to the model as a structured error, once. **A reply that looks
 *   like a call but isn't** gets one retry too.
 * - **Plain text** is the answer. It streams as [AssistantEvent.AnswerDelta] as soon as it can't
 *   be a tool call any more; an answer written as `{"answer": "…"}` streams its string. Before
 *   it counts, [GroundingChecker] checks its numbers against the results, snapshot, notes and
 *   chat. A number from nowhere retracts the answer and asks once more, with the numbers named;
 *   a second miss shows [TemplateAnswer] (the last result's figures), or fails as
 *   [FailureReason.UNGROUNDED] when no result ran.
 *
 * Every question gets its own session, opened with the system prompt already read: the first one
 * when it's asked, each later one in the background (on [prepareDispatcher]) as soon as the
 * previous question ends, so it's ready by the time the user asks again. Not forks of one parent:
 * on LiteRT-LM every fork of a parent shares its KV cache, earlier questions leave their tokens
 * in it, and the first turn on each new fork then waited 2-8 s before its first token, growing
 * over the first questions; a fork also takes 2-3 s to make (#161). A fresh session's first turn
 * only reads the question.
 *
 * Cancelling a question cancels its session only (`LlmSession`'s cancel rules); the loaded model
 * stays. [release] closes everything and unloads the model (see [unloadOnRelease]).
 */
class LocalModelEngine(
    private val llm: LlmEngine,
    private val ledgers: ToolLedgerSource,
    private val contexts: TurnContextSource = TurnContextSource.BASIC,
    private val prompts: PromptBuilder = PromptBuilder(),
    private val maxToolCalls: Int = MAX_TOOL_CALLS,
    private val toolDispatcher: CoroutineDispatcher = Dispatchers.Default,
    /**
     * Whether [release] unloads [llm]. False when something else owns the model and shares it
     * (the app's model host, which extraction uses too): then [release] only stops the question
     * and closes this engine's sessions, and the owner decides when to unload.
     */
    private val unloadOnRelease: Boolean = true,
    /** Where the next question's session is opened in the background. */
    prepareDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : AssistantEngine {

    init {
        require(maxToolCalls >= 1) { "maxToolCalls must be at least 1" }
    }

    /** Pick tools with grammar-constrained decoding where the runtime can (as G1 measured it). */
    private val constrained = llm.capabilities.constrainedJson

    private val lock = Mutex()

    /** Opens the next question's session while nobody is asking. */
    private val background = CoroutineScope(SupervisorJob() + prepareDispatcher)

    /** The next question's session, opening or open; guarded by [lock]. */
    private var prepared: Deferred<LlmSession>? = null

    @Volatile
    private var running: Job? = null

    override fun ask(request: AssistantRequest): Flow<AssistantEvent> = flow {
        lock.withLock {
            running = currentCoroutineContext()[Job]
            try {
                answer(request)
            } finally {
                running = null
            }
        }
    }

    override suspend fun release() {
        running?.cancel()
        lock.withLock {
            discardPrepared()
            if (unloadOnRelease && llm.isLoaded) llm.unload()
        }
    }

    private suspend fun FlowCollector<AssistantEvent>.answer(request: AssistantRequest) {
        val ledger = ledgers.current()
        val found = contexts.contextFor(request.question, ledger)
        val period = PeriodParser(ledger.today, ledger.financialYearStart)
            .parse(request.question, request.history.map { it.question })
        val context = found.copy(
            history = request.history,
            terms = found.terms.edited(request.termEdits).copy(earlier = request.history.map { it.question }),
            period = period,
        )
        try {
            session().use { session -> Loop(session, ledger, context, this).run(request.question) }
        } finally {
            // Also after a cancelled or failed question: the next one shouldn't wait either.
            prepareNext()
        }
    }

    /**
     * This question's session: the one prepared in the background, or a new one (loading the
     * model first if needed).
     */
    private suspend fun FlowCollector<AssistantEvent>.session(): LlmSession {
        val ready = prepared?.let { next ->
            prepared = null
            // A failed open (the model went away meanwhile) is opened again below.
            runCatching { next.await() }.getOrNull()?.takeIf { it.isUsable }
                ?: run {
                    next.closeWhenDone()
                    null
                }
        }
        if (ready != null && llm.isLoaded) return ready
        ready?.close()
        if (!llm.isLoaded) {
            emit(AssistantEvent.PreparingModel)
            llm.load()
        }
        return open()
    }

    /** Starts opening the next question's session, if the model is loaded and none is on its way. */
    private fun prepareNext() {
        if (prepared != null || !llm.isLoaded) return
        prepared = background.async { open() }
    }

    /** Stops the next question's session from opening, or closes it. */
    private suspend fun discardPrepared() {
        val next = prepared ?: return
        prepared = null
        next.cancelAndJoin()
        next.closeWhenDone()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun Deferred<LlmSession>.closeWhenDone() {
        if (isCompleted && !isCancelled) runCatching { getCompleted() }.getOrNull()?.close()
    }

    private suspend fun open(): LlmSession = llm.openSession(
        SessionOptions(
            systemPrompt = prompts.systemPrompt(),
            prefillSystemPrompt = true,
            constrainedOutput = constrained,
        ),
    )

    /** One question's turns on its own session. */
    private inner class Loop(
        private val session: LlmSession,
        private val ledger: ToolLedger,
        private val context: TurnContext,
        private val events: FlowCollector<AssistantEvent>,
    ) {
        private val runs = mutableListOf<ToolOutcome>()
        private val executor by lazy { ToolExecutor(ledger, context.terms, context.period) }
        private val periodCheck by lazy { PeriodCheck(ledger) }
        private var retriedPeriod = false
        private var calls = 0
        private var retriedInvalid = false
        private var retriedMalformed = false
        private var retriedUngrounded = false
        private lateinit var question: String

        /** Whether the next reply picks a tool (constrained to [ReplySchema]) rather than answers from a result. */
        private var choosing = true

        suspend fun run(question: String) {
            this.question = question
            var message: String? = prompts.question(question, context)
            while (message != null) message = turn(message)
        }

        /** Sends [message]; returns the next message for the model, or null when the question is over. */
        private suspend fun turn(message: String): String? {
            val reply = reply(message, constrain = constrained && choosing)
            val parsed = ToolCallParser.parse(reply.text)
            if (reply.streamed && parsed !is ParsedReply.Answer) events.emit(AssistantEvent.AnswerRetracted)
            return when (parsed) {
                is ParsedReply.Answer -> finish(parsed.text, reply.streamed)

                is ParsedReply.Malformed -> retryOrFail(!retriedMalformed, FailureReason.MALFORMED_REPLY) {
                    retriedMalformed = true
                    choosing = true
                    prompts.malformedReply()
                }

                is ParsedReply.Call -> call(parsed)
            }
        }

        private suspend fun call(parsed: ParsedReply.Call): String? {
            if (calls == maxToolCalls) return fail(FailureReason.TOO_MANY_TOOL_CALLS)
            calls++
            events.emit(AssistantEvent.CheckingData(parsed.call))
            val outcome = withContext(toolDispatcher) { executor.execute(parsed.call) }
            runs += outcome
            events.emit(AssistantEvent.ToolFinished(outcome))
            val next = prompts.toolResult(outcome, callsLeft = maxToolCalls - calls, question = question)
            // After a result the model answers in free text (streamed); after an error it picks again.
            choosing = outcome is ToolOutcome.Rejected
            return if (outcome is ToolOutcome.Rejected) {
                retryOrFail(!retriedInvalid, FailureReason.INVALID_ARGUMENTS) {
                    retriedInvalid = true
                    next
                }
            } else {
                next
            }
        }

        private suspend fun finish(text: String, streamed: Boolean): String? {
            if (text.isBlank()) return fail(FailureReason.EMPTY_ANSWER)
            val check = GroundingChecker.check(text, GroundingChecker.sources(question, context, runs))
            return if (check.grounded) {
                checkPeriod(text, streamed)
            } else {
                if (streamed) events.emit(AssistantEvent.AnswerRetracted)
                ungrounded(check)
            }
        }

        /**
         * The no-silent-substitution check (#270) on a grounded answer: results that don't cover the
         * asked period get one corrected call; an answer naming another period is asked once more.
         * After that, the answer says plainly what it covers, never a figure under the asked period's name.
         * An answer over a range that starts before the first record says so.
         */
        private suspend fun checkPeriod(text: String, streamed: Boolean): String? {
            val verdict = periodCheck.check(context.period, runs, text)
            val retry = verdict != PeriodVerdict.Fine && !retriedPeriod
            retriedPeriod = retriedPeriod || retry
            // A corrected call needs a call left; a relabelled answer is only asked for again.
            val corrected = retry && (verdict !is PeriodVerdict.NotCovered || calls < maxToolCalls)
            if (corrected) choosing = verdict is PeriodVerdict.NotCovered
            val final = periodAnswer(text, verdict, periodCheck.recordsFrom(runs))
            // What the user saw so far makes way for anything else.
            val stale = streamed && (retry || final != text.trim())
            if (stale) events.emit(AssistantEvent.AnswerRetracted)
            if (corrected) return prompts.periodMismatch(verdict)
            if (!streamed || stale) events.emit(AssistantEvent.AnswerDelta(final))
            return answered(final, if (retriedUngrounded) Grounding.RETRIED else Grounding.FIRST_TRY)
        }

        /** Asks once more with the stray numbers named; after that, the template or a failure. */
        private suspend fun ungrounded(check: GroundingResult): String? {
            if (!retriedUngrounded) {
                retriedUngrounded = true
                choosing = false
                return prompts.ungrounded(check.ungrounded)
            }
            val template = TemplateAnswer.of(runs)
            return if (template == null) {
                fail(FailureReason.UNGROUNDED)
            } else {
                events.emit(AssistantEvent.AnswerDelta(template))
                answered(template, Grounding.TEMPLATE)
            }
        }

        private suspend fun answered(text: String, grounding: Grounding): String? {
            events.emit(AssistantEvent.Answered(AssistantAnswer(text, runs.toList(), context, grounding)))
            return null
        }

        private suspend fun retryOrFail(canRetry: Boolean, reason: FailureReason, retry: () -> String): String? =
            if (canRetry) retry() else fail(reason)

        private suspend fun fail(reason: FailureReason): String? {
            events.emit(AssistantEvent.Failed(reason, runs.toList()))
            return null
        }

        /**
         * The model's whole reply to [message], streaming its answer as it comes. Until the reply
         * shows what it is, it is held back. An answer object (`{"answer": "…"}`, the only answer
         * a [constrain]ed reply can give, and on the phone the usual way the model writes any
         * answer) streams its string as it decodes ([JsonAnswerStream]). Unconstrained text that
         * can no longer be a tool call streams as it is. Anything else, a tool call above all, is
         * read whole.
         */
        private suspend fun reply(message: String, constrain: Boolean): Reply {
            val text = StringBuilder()
            var stream = Stream.HELD
            var shown = 0
            val options = GenerationOptions(
                maxOutputTokens = MAX_OUTPUT_TOKENS,
                jsonSchema = if (constrain) ReplySchema.json else null,
            )
            session.generate(message, options).collect { token ->
                text.append(token.text)
                if (stream == Stream.HELD) stream = streamFor(text, constrain)
                when (stream) {
                    Stream.HELD -> Unit

                    Stream.TEXT -> {
                        val piece = if (shown == 0) text.toString().trimStart() else token.text
                        shown += piece.length
                        events.emit(AssistantEvent.AnswerDelta(piece))
                    }

                    Stream.ANSWER_OBJECT -> {
                        val value = checkNotNull(JsonAnswerStream.valueSoFar(text))
                        if (value.length > shown) {
                            events.emit(AssistantEvent.AnswerDelta(value.substring(shown)))
                            shown = value.length
                        }
                    }
                }
            }
            return Reply(text.toString(), streamed = shown > 0)
        }

        private fun streamFor(text: CharSequence, constrain: Boolean): Stream = when {
            JsonAnswerStream.valueSoFar(text) != null -> Stream.ANSWER_OBJECT
            !constrain && !ToolCallParser.mayBeCall(text.toString()) -> Stream.TEXT
            else -> Stream.HELD
        }
    }

    private class Reply(val text: String, val streamed: Boolean)

    /** How a reply streams, once it shows what it is. */
    private enum class Stream { HELD, TEXT, ANSWER_OBJECT }

    companion object {
        /** PROJECT §8: at most 3 tool calls per question. */
        const val MAX_TOOL_CALLS = 3

        /** An answer is at most about 100 words; this leaves room for scripts that take more tokens per word. */
        const val MAX_OUTPUT_TOKENS = 400
    }
}

/**
 * [text] as shown after the period check (#270): what the results really cover said first when
 * they don't cover the asked period, and the first record's day ([recordsFrom]) when the range
 * starts earlier and the answer doesn't say so.
 */
internal fun periodAnswer(text: String, verdict: PeriodVerdict, recordsFrom: String?): String {
    val lead = when (verdict) {
        is PeriodVerdict.NotCovered -> if (verdict.used.isEmpty()) {
            "I couldn't look at ${verdict.asked} for this."
        } else {
            "I can only look at ${verdict.used.joinToString(" and ")} here, not ${verdict.asked}."
        }

        is PeriodVerdict.Mislabelled -> "These figures are for ${verdict.asked}."

        PeriodVerdict.Fine -> null
    }
    val records = recordsFrom?.takeIf { !RECORDS.containsMatchIn(text) }?.let {
        "Your records start on $it, so this covers only part of that period."
    }
    return listOfNotNull(lead, text.trim(), records).joinToString(" ")
}

/** An answer that already says where the records start. */
private val RECORDS = Regex("""(?i)\brecords?\b""")

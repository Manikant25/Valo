package com.manikant.valo.ai.assistant

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.domain.tools.PeriodCheck
import com.manikant.valo.domain.tools.PeriodParser
import com.manikant.valo.domain.tools.PeriodVerdict
import com.manikant.valo.domain.tools.QuestionIntentParser
import com.manikant.valo.domain.tools.QuestionTerms
import com.manikant.valo.domain.tools.ToolExecutor
import com.manikant.valo.domain.tools.ToolLedger
import com.manikant.valo.domain.tools.ToolOutcome
import com.manikant.valo.domain.tools.userCategories
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile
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
 *
 * Every question's stages are timed ([QuestionTimings], #282) and handed to [timings] when it ends.
 */
@Suppress("TooManyFunctions") // A question's steps: context, session, the next one's, and their cleanup.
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
    /** Gets each question's stage times (#282). */
    private val timings: TimingSink = TimingSink.NONE,
    private val nanoTime: () -> Long = System::nanoTime,
    /**
     * Whether a question that can only mean one tool skips the tool-pick turn ([ObviousTool],
     * #282): the app runs the tool and the model only answers.
     */
    private val routeObvious: Boolean = true,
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
    private var prepared: Deferred<Opened>? = null

    @Volatile
    private var running: Job? = null

    override fun ask(request: AssistantRequest): Flow<AssistantEvent> = flow {
        lock.withLock {
            running = currentCoroutineContext()[Job]
            val clock = QuestionClock(nanoTime)
            val events = FlowCollector<AssistantEvent> { event ->
                if (event is AssistantEvent.AnswerDelta) clock.answerShown()
                emit(event)
            }
            try {
                events.answer(request, clock)
            } finally {
                running = null
                timings.question(clock.finish())
            }
        }
    }

    override suspend fun prepare() {
        // A question running now opens the next session itself when it ends.
        if (!lock.tryLock()) return
        try {
            if (!llm.isLoaded) llm.load()
            prepareNext()
        } finally {
            lock.unlock()
        }
    }

    override suspend fun release() {
        running?.cancel()
        lock.withLock {
            discardPrepared()
            if (unloadOnRelease && llm.isLoaded) llm.unload()
        }
    }

    private suspend fun FlowCollector<AssistantEvent>.answer(request: AssistantRequest, clock: QuestionClock) {
        OutOfReach.answer(request.question)?.let { text ->
            // Something Valo can't work out yet: a fixed, kind answer, no model and no guess.
            emit(AssistantEvent.AnswerDelta(text))
            emit(
                AssistantEvent.Answered(
                    AssistantAnswer(text, emptyList(), TurnContext(today = ledgers.current().today)),
                ),
            )
            return
        }
        val ledger = clock.stage(Stage.LEDGER) { ledgers.current() }
        try {
            coroutineScope {
                // The context is worked out while the session is found, opened or the model loaded (#282):
                // neither needs the other, and each can take a second or more on the phone.
                val context = async(toolDispatcher) {
                    val start = clock.now()
                    contextFor(request, ledger).also { clock.addLater(Stage.CONTEXT, start, clock.now()) }
                }
                // A failure here ends the scope, which cancels the context too.
                session(clock).use { Loop(it, ledger, context.await(), this@answer, clock).run(request.question) }
            }
        } finally {
            // Also after a cancelled or failed question: the next one shouldn't wait either.
            prepareNext()
        }
    }

    /** The question's context: snapshot, terms (carried over for a follow-up), examples, period and intent. */
    private suspend fun contextFor(request: AssistantRequest, ledger: ToolLedger): TurnContext {
        val found = contexts.contextFor(request.question, ledger)
        val earlier = request.history.map { it.question }
        val parser = PeriodParser(ledger.today, ledger.financialYearStart)
        val period = parser.parse(request.question, earlier)
        val terms = carriedTerms(found.terms, request, ledger, parser).edited(request.termEdits).copy(earlier = earlier)
        return found.copy(
            history = request.history,
            terms = terms,
            period = period,
            intent = QuestionIntentParser(ledger.snapshot.homeCurrency.code).parse(request.question, terms),
        )
    }

    /**
     * [found], or for a follow-up that names no terms ("and last month?" after "food this month")
     * the latest earlier question's terms, so the filter carries over as the period does.
     */
    private suspend fun carriedTerms(
        found: QuestionTerms,
        request: AssistantRequest,
        ledger: ToolLedger,
        parser: PeriodParser,
    ): QuestionTerms {
        if (found.terms.isNotEmpty() || request.history.isEmpty() || !parser.isFollowUp(request.question)) return found
        val earlier = request.history.asReversed()
            .map { turn -> contexts.termsFor(turn.question, ledger) }
            .filter { it.terms.isNotEmpty() && !it.except }
        // "and both together?": every earlier question's terms; otherwise the latest one's.
        val carried = if (BOTH.containsMatchIn(request.question)) {
            earlier.flatMap {
                it.terms
            }
        } else {
            earlier.firstOrNull()?.terms
        }
        return if (carried.isNullOrEmpty()) found else found.copy(terms = carried.distinctBy { it.concept })
    }

    /**
     * This question's session: the one prepared in the background, or a new one (loading the
     * model first if needed).
     */
    private suspend fun FlowCollector<AssistantEvent>.session(clock: QuestionClock): LlmSession {
        val ready = prepared?.let { next ->
            prepared = null
            clock.sessionReady = next.isCompleted
            // A failed open (the model went away meanwhile) is opened again below.
            clock.stage(Stage.SESSION_WAIT) { runCatching { next.await() }.getOrNull() }
                ?.takeIf { it.session.isUsable }
                ?: run {
                    next.closeWhenDone()
                    null
                }
        }
        if (ready != null && llm.isLoaded) {
            clock.sessionOpenMs = ready.ms
            return ready.session
        }
        ready?.session?.close()
        if (!llm.isLoaded) {
            emit(AssistantEvent.PreparingModel)
            clock.stage(Stage.MODEL_LOAD) { llm.load() }
        }
        val start = clock.now()
        return clock.stage(Stage.SESSION_OPEN) {
            open()
        }.also { clock.sessionOpenMs = clock.millis(clock.now() - start) }
    }

    /** Starts opening the next question's session, if the model is loaded and none is on its way. */
    private fun prepareNext() {
        if (prepared != null || !llm.isLoaded) return
        prepared = background.async {
            val start = nanoTime()
            val session = open()
            Opened(session, (nanoTime() - start) / NANOS_PER_MILLI)
        }
    }

    /** Stops the next question's session from opening, or closes it. */
    private suspend fun discardPrepared() {
        val next = prepared ?: return
        prepared = null
        next.cancelAndJoin()
        next.closeWhenDone()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun Deferred<Opened>.closeWhenDone() {
        if (isCompleted && !isCancelled) runCatching { getCompleted() }.getOrNull()?.session?.close()
    }

    /** A session opened in the background, and how long opening it took. */
    private class Opened(val session: LlmSession, val ms: Long)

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
        private val clock: QuestionClock,
    ) {
        private val runs = mutableListOf<ToolOutcome>()
        private val executor by lazy { ToolExecutor(ledger, context.terms, context.period, context.intent) }

        /** The user's own categories in this ledger: the grammar lets a filter name them too. */
        private val userCategories by lazy { ledger.userCategories() }
        private val periodCheck by lazy { PeriodCheck(ledger) }
        private var retriedPeriod = false
        private var calls = 0
        private var retriedInvalid = false
        private var retriedMalformed = false
        private var retriedUngrounded = false
        private lateinit var question: String

        /** Whether the next reply picks a tool (constrained to [ReplySchema]) rather than answers from a result. */
        private var choosing = true

        /** Why the next turn runs, for its timing. */
        private var kind = TurnKind.PICK

        suspend fun run(question: String) {
            this.question = question
            // A breakdown of two periods as a table: the app runs both and writes it (#274).
            if (routeObvious && sideBySide(question)) return
            val obvious = if (routeObvious) ObviousTool.route(question, context) else null
            var message: String? = if (obvious == null) {
                prompts.question(question, context)
            } else {
                // The app picks the tool: its result and the question go to the model in one turn.
                call(ParsedReply.Call(obvious))?.let { result -> prompts.routedAnswer(question, context, result) }
            }
            while (message != null) message = turn(message)
        }

        /**
         * Answers a breakdown table over several periods ([SideBySide]: two periods, or month by
         * month) with no model turn: the breakdowns run on the question's filter but not its period
         * (which would turn them into one comparison or one range), and are shown as tool runs.
         * False, with nothing shown, when it doesn't fit.
         */
        private suspend fun sideBySide(question: String): Boolean {
            val plain = ToolExecutor(ledger, context.terms)
            val plan = SideBySide.plan(question, context, ledger)
            val outcomes = plan?.calls?.map { call ->
                clock.stage(Stage.TOOL) { withContext(toolDispatcher) { plain.execute(call) } }
            }
            val built = outcomes?.let { SideBySide.table(plan, it, TableNotes.wanted(question)) } ?: return false
            outcomes.forEach { outcome ->
                calls++
                events.emit(AssistantEvent.CheckingData(outcome.call))
                runs += outcome
                events.emit(AssistantEvent.ToolFinished(outcome))
            }
            events.emit(AssistantEvent.AnswerDelta(built))
            answered(built, Grounding.FIRST_TRY)
            return true
        }

        /** Sends [message]; returns the next message for the model, or null when the question is over. */
        private suspend fun turn(message: String): String? {
            val reply = reply(message, constrain = constrained && choosing)
            return when {
                // The stream stopped at a number from nowhere: the answer is what came before its sentence.
                reply.cut != null -> {
                    // Decoding was stopped, so this session can't take a corrected call: the period
                    // check may only say plainly what the answer covers.
                    retriedPeriod = true
                    checkPeriod(reply.cut, reply.streamed, Grounding.TRIMMED)
                }

                // Cut off by the token ceiling: the answer streamed so far, back to its last whole sentence.
                reply.atCeiling && reply.answer != null ->
                    finish(StreamCheck.wholeSentences(reply.answer), reply.streamed)

                else -> parsedTurn(reply)
            }
        }

        private suspend fun parsedTurn(reply: Reply): String? {
            val parsed = ToolCallParser.parse(reply.text)
            if (reply.streamed && parsed !is ParsedReply.Answer) events.emit(AssistantEvent.AnswerRetracted)
            return when (parsed) {
                is ParsedReply.Answer -> finish(parsed.text, reply.streamed)

                is ParsedReply.Malformed -> retryOrFail(!retriedMalformed, FailureReason.MALFORMED_REPLY) {
                    retriedMalformed = true
                    choosing = true
                    kind = TurnKind.RETRY_MALFORMED
                    prompts.malformedReply()
                }

                is ParsedReply.Call -> call(parsed)
            }
        }

        private suspend fun call(parsed: ParsedReply.Call): String? {
            if (calls == maxToolCalls) return fail(FailureReason.TOO_MANY_TOOL_CALLS)
            calls++
            events.emit(AssistantEvent.CheckingData(parsed.call))
            val outcome = clock.stage(Stage.TOOL) { withContext(toolDispatcher) { executor.execute(parsed.call) } }
            runs += outcome
            events.emit(AssistantEvent.ToolFinished(outcome))
            // The biggest few, a table on request, an exclusion that took nothing out: the app writes those (#270).
            val built = (outcome as? ToolOutcome.Done)?.let {
                BuiltAnswer.checked(question, context, it, runs, periodCheck)
            }
            val next = prompts.toolResult(outcome, maxToolCalls - calls, question, context.intent)
            // After a result the model answers in free text (streamed); after an error it picks again.
            choosing = outcome is ToolOutcome.Rejected
            kind = if (outcome is ToolOutcome.Rejected) TurnKind.RETRY_INVALID else TurnKind.ANSWER
            return when {
                built != null -> {
                    events.emit(AssistantEvent.AnswerDelta(built))
                    answered(built, Grounding.FIRST_TRY)
                }

                outcome is ToolOutcome.Rejected -> retryOrFail(!retriedInvalid, FailureReason.INVALID_ARGUMENTS) {
                    retriedInvalid = true
                    next
                }

                else -> next
            }
        }

        private suspend fun finish(text: String, streamed: Boolean): String? {
            if (text.isBlank()) return fail(FailureReason.EMPTY_ANSWER)
            val sources = GroundingChecker.sources(question, context, runs)
            val (check, kept) = clock.stage(Stage.CHECK) {
                val check = GroundingChecker.check(text, sources)
                // A number from nowhere after the first sentence: keep the sentences before it (#274).
                val kept = if (check.grounded) {
                    null
                } else {
                    StreamCheck(sources).inspect(text, complete = true).bad
                        ?.let { StreamCheck.keepBefore(text, it) }
                }
                check to kept
            }
            return when {
                check.grounded -> checkPeriod(text, streamed)

                kept != null -> checkPeriod(kept, streamed, Grounding.TRIMMED)

                else -> {
                    if (streamed) events.emit(AssistantEvent.AnswerRetracted)
                    ungrounded(check)
                }
            }
        }

        /**
         * The no-silent-substitution check (#270) on a grounded answer: results that don't cover the
         * asked period get one corrected call; an answer naming another period is asked once more.
         * After that, the answer says plainly what it covers, never a figure under the asked period's name.
         * An answer over a range that starts before the first record says so.
         */
        private suspend fun checkPeriod(text: String, streamed: Boolean, grounding: Grounding? = null): String? {
            val verdict = clock.stage(Stage.CHECK) { periodCheck.check(context.period, runs, text) }
            val retry = verdict != PeriodVerdict.Fine && !retriedPeriod
            retriedPeriod = retriedPeriod || retry
            // A corrected call needs a call left; a relabelled answer is only asked for again.
            val corrected = retry && (verdict !is PeriodVerdict.NotCovered || calls < maxToolCalls)
            if (corrected) choosing = verdict is PeriodVerdict.NotCovered
            val final = periodAnswer(withoutFiller(text), verdict, periodCheck.recordsNote(runs))
            // What the user saw so far makes way for anything else.
            val stale = streamed && (retry || final != text.trim())
            if (stale) events.emit(AssistantEvent.AnswerRetracted)
            if (corrected) {
                kind = TurnKind.RETRY_PERIOD
                return prompts.periodMismatch(verdict)
            }
            if (!streamed || stale) events.emit(AssistantEvent.AnswerDelta(final))
            return answered(final, grounding ?: if (retriedUngrounded) Grounding.RETRIED else Grounding.FIRST_TRY)
        }

        /** Asks once more with the stray numbers named; after that, the template or a failure. */
        private suspend fun ungrounded(check: GroundingResult): String? {
            if (!retriedUngrounded) {
                retriedUngrounded = true
                choosing = false
                kind = TurnKind.RETRY_GROUNDING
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
            // Whatever cut or relabelled it, an answer is never shown as an empty bubble: say it failed.
            if (text.isBlank()) return fail(FailureReason.EMPTY_ANSWER)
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
         *
         * An answer streams only as far as its numbers are checked ([StreamCheck], #274): a number
         * still being written waits, and a number from nowhere stops the stream. After a whole
         * sentence, decoding stops and the reply is [Reply.cut] to the sentences before; in the
         * first sentence, decoding goes on unseen, so the session can still take the retry.
         */
        private suspend fun reply(message: String, constrain: Boolean): Reply {
            val text = StringBuilder()
            var stream = Stream.HELD
            var shown = 0
            var tokens = 0
            var held = false
            var cut: String? = null
            val check = StreamCheck(GroundingChecker.sources(question, context, runs))
            val options = GenerationOptions(
                maxOutputTokens = MAX_OUTPUT_TOKENS,
                jsonSchema = if (constrain) ReplySchema.json(userCategories) else null,
            )
            val started = clock.now()
            var first: Long? = null
            val turnKind = kind
            try {
                session.generate(message, options).takeWhile { cut == null }.collect { token ->
                    if (first == null) first = clock.now()
                    text.append(token.text)
                    tokens++
                    if (stream == Stream.HELD) stream = streamFor(text, constrain)
                    val answer = answerSoFar(text, stream)
                    if (answer == null || held) return@collect
                    val seen = check.inspect(answer, complete = false)
                    if (seen.bad != null) {
                        cut = StreamCheck.keepBefore(answer, seen.bad)
                        held = true
                    }
                    if (seen.showable > shown) {
                        events.emit(AssistantEvent.AnswerDelta(answer.substring(shown, seen.showable)))
                        shown = seen.showable
                    }
                }
            } finally {
                val turn = TurnTime(
                    kind = turnKind,
                    constrained = constrain,
                    firstTokenMs = first?.let { clock.millis(it - started) },
                    pieces = tokens,
                    stats = runCatching { session.lastStats() }.getOrNull(),
                )
                clock.add(Stage.TURN, started, clock.now(), turn)
            }
            val atCeiling =
                tokens >= MAX_OUTPUT_TOKENS || EstimatedTokenCounter.count(text.toString()) >= MAX_OUTPUT_TOKENS
            return Reply(text.toString(), shown > 0, answerSoFar(text, stream), cut, atCeiling)
        }
    }

    /** How a reply streams, from what it shows so far. */
    private fun streamFor(text: CharSequence, constrain: Boolean): Stream = when {
        JsonAnswerStream.valueSoFar(text) != null -> Stream.ANSWER_OBJECT
        !constrain && !ToolCallParser.mayBeCall(text.toString()) -> Stream.TEXT
        else -> Stream.HELD
    }

    /** The answer's words so far: the text itself, or an answer object's string; null while held. */
    private fun answerSoFar(text: CharSequence, stream: Stream): String? = when (stream) {
        Stream.HELD -> null
        Stream.TEXT -> text.toString().trimStart()
        Stream.ANSWER_OBJECT -> JsonAnswerStream.valueSoFar(text)
    }

    /**
     * One reply: its [text], whether any of its answer was shown, the [answer] words it streamed,
     * the [cut] answer when a number from nowhere stopped it, and whether it reached the token
     * ceiling ([atCeiling]).
     */
    private class Reply(
        val text: String,
        val streamed: Boolean,
        val answer: String? = null,
        val cut: String? = null,
        val atCeiling: Boolean = false,
    )

    /** How a reply streams, once it shows what it is. */
    private enum class Stream { HELD, TEXT, ANSWER_OBJECT }

    companion object {
        /** A follow-up that puts the earlier questions' things together. */
        private val BOTH = Regex("""(?i)\b(both|together|combined|all of them|all three)\b""")

        /** PROJECT §8: at most 3 tool calls per question. */
        const val MAX_TOOL_CALLS = 3

        /**
         * A safety net only (#274): the length guide asks for at most a short paragraph or a small
         * table, well under this. An answer that reaches it is cut back to its last whole sentence.
         */
        const val MAX_OUTPUT_TOKENS = 400

        private const val NANOS_PER_MILLI = 1_000_000L
    }
}

/**
 * [text] as shown after the period check (#270): what the results really cover said first when
 * they don't cover the asked period, and where the records start ([recordsNote]) when the range
 * starts or ends before them and the answer doesn't say so.
 */
internal fun periodAnswer(text: String, verdict: PeriodVerdict, recordsNote: String?): String {
    val lead = when (verdict) {
        is PeriodVerdict.NotCovered -> if (verdict.used.isEmpty()) {
            "I couldn't look at ${verdict.asked} for this."
        } else {
            "I can only look at ${verdict.used.joinToString(" and ")} here, not ${verdict.asked}."
        }

        is PeriodVerdict.Mislabelled -> "These figures are for ${verdict.asked}."

        // The model's words left the asked figure out or called it something else: say it plainly instead.
        is PeriodVerdict.MissingFigures -> return listOfNotNull(verdict.sentence, recordsNote).joinToString(" ")

        PeriodVerdict.Fine -> null
    }
    val records = recordsNote?.takeIf { !RECORDS.containsMatchIn(text) }
    return listOfNotNull(lead, inFirstPerson(text.trim()), records).joinToString(" ")
}

/**
 * [text] with "the tool could not find…" said as Valo would: "I couldn't find…". The user never
 * sees a tool; a decline should sound like the friend the prompt asks for (#274).
 */
internal fun inFirstPerson(text: String): String = TOOL_SAYS.replace(text, "I couldn't find")

private val TOOL_SAYS = Regex(
    """(?i)\b(?:the|this|my) (?:tools?|search|lookup|query) """ +
        """(?:could not|couldn't|did not|didn't|does not|doesn't|cannot|can't|was unable to) """ +
        """(?:find|return|show|provide|see)""",
)

/** An answer that already says where the records start. */
private val RECORDS = Regex("""(?i)\brecords?\b""")

/**
 * [text] without a closing line that only restates the answer ("That's what the spending was for
 * that period."), which the length guide asks the model not to write and it sometimes still did
 * (#274). Only a last sentence with no figure, after at least one other, is dropped.
 */
internal fun withoutFiller(text: String): String {
    val trimmed = text.trim()
    val last = FILLER.find(trimmed) ?: return trimmed
    val before = trimmed.substring(0, last.range.first).trim()
    return if (before.any(Char::isLetter)) before else trimmed
}

private val FILLER = Regex(
    """(?i)(?<=[.!?]\s|\n)(?:so,? )?(?:that's|that is|this is) (?:what|how much|the total|your total|the amount|""" +
        """your spending|the spending)\b[^.!?\n\d]{0,60}\b(?:period|time|month|week|year|range|days)\s*[.!]?\s*$""",
)

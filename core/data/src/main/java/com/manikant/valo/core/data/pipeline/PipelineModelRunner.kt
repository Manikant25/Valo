package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.ExtractionPrompts
import com.manikant.valo.core.data.llm.ModelRunOutcome
import com.manikant.valo.core.database.ModelAnswerStore
import com.manikant.valo.domain.ingest.IngestResult
import com.manikant.valo.domain.ingest.llm.ExtractionJson
import com.manikant.valo.domain.ingest.llm.ExtractionRequest
import com.manikant.valo.domain.ingest.llm.LlmExtraction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/**
 * Runs the on-device model over the messages no template read, for [DefaultPipelineRepository].
 *
 * The model runs outside the repository's [lock], one message at a time: the screens, a
 * backfill or a review never wait for it, and an answer for a session that was replaced
 * meanwhile (a new persona, a clear) is dropped. Each answer is stored ([answers]) before it is
 * applied, so work stopped half way resumes without asking again. Only one run at a time.
 *
 * Only messages from the last [MAX_AGE] wait for the model ([oldest]): on a large inbox the
 * backlog took hours (#243 QA-33). Older ones the templates couldn't read stay in the review queue
 * for the user, as they do in lite mode. Messages answered before are read from [answers], and
 * the model reads several per session (#336).
 */
internal class PipelineModelRunner(
    /** The repository's gate: answers are applied through it, so a restore holds them back. */
    private val gate: PipelineGate,
    private val holder: PipelineStateHolder,
    private val model: ExtractionModelHost,
    private val answers: ModelAnswerStore,
    private val workDispatcher: CoroutineDispatcher,
    private val nanoTime: () -> Long,
    /** The oldest a message may be for the model to read it; `null` reads every one. */
    private val oldest: () -> Instant? = { null },
    /** The repository's current session; read under [lock] only. */
    private val session: () -> PipelineSession,
) {
    private val lock = gate.lock
    private val runLock = Mutex()

    private class Waiting(val session: PipelineSession, val id: String, val request: ExtractionRequest)

    /** Reads the waiting messages, newest first, at most [maxMessages], loading the model if needed. */
    suspend fun run(maxMessages: Int?): ModelRunOutcome = runLock.withLock {
        holder.modelQueue { it.copy(running = true) }
        try {
            var read = 0
            var outcome: ModelRunOutcome? = null
            while (outcome == null) {
                val next = lock.withLock { next() }
                outcome = when {
                    next == null -> ModelRunOutcome.Done
                    maxMessages != null && read >= maxMessages -> ModelRunOutcome.MoreLeft
                    !read(next, loadModel = true) -> ModelRunOutcome.Lite
                    else -> null
                }
                read++
            }
            outcome
        } finally {
            withContext(NonCancellable) {
                lock.withLock { refreshWaiting() }
                holder.modelQueue { it.copy(running = false) }
            }
        }
    }

    /**
     * Reads live message [messageId] now if the model is loaded. False when it has to wait for the
     * background work (the model isn't loaded, or can't be used).
     */
    suspend fun readIfLoaded(messageId: String): Boolean = runLock.withLock {
        val waiting = lock.withLock {
            val current = session()
            current.modelRequest(messageId)?.let { Waiting(current, messageId, it) }
        }
        waiting == null || (model.loadedExtractor() != null && read(waiting, loadModel = false))
    }

    /** Publishes how many messages wait for the model. Call under the lock. */
    suspend fun refreshWaiting() {
        val waiting = session().awaitingModel(oldest()).size
        holder.modelQueue { it.copy(waiting = waiting) }
    }

    /** The newest waiting message of the current session, with what to ask about it. */
    private suspend fun next(): Waiting? {
        val current = session()
        return current.awaitingModel(oldest()).firstOrNull()?.let { id ->
            current.modelRequest(id)?.let { Waiting(current, id, it) }
        }
    }

    /** Answers one message from the stored answers or the model; false when the model can't be used. */
    private suspend fun read(waiting: Waiting, loadModel: Boolean): Boolean {
        val fingerprint = fingerprint(waiting.request)
        val stored = answers.answer(waiting.id, fingerprint)?.let(ExtractionJson::parse)
        if (stored != null) holder.modelQueue { it.copy(read = it.read + 1, fromStore = it.fromStore + 1) }
        val answer = stored?.let { Answer(it) } ?: ask(waiting, fingerprint, loadModel)
        if (answer != null) apply(waiting, answer.extraction)
        return answer != null
    }

    /** The model's answer, which may be none (`Answer(null)`); `null` when the model can't be used. */
    private class Answer(val extraction: LlmExtraction?)

    /**
     * A runtime failure means lite mode, never a crash. When the model's process was killed
     * mid-message, the message is asked once more on a new process (if this may load the model).
     */
    private suspend fun ask(waiting: Waiting, fingerprint: String, loadModel: Boolean): Answer? {
        var attempt: Attempt = Attempt.Retry
        var tries = if (loadModel) ATTEMPTS else 1
        while (attempt == Attempt.Retry && tries-- > 0) attempt = attempt(waiting, fingerprint, loadModel)
        return (attempt as? Attempt.Read)?.answer
    }

    private sealed interface Attempt {
        class Read(val answer: Answer) : Attempt

        /** The model's process died under it: a new one may read it. */
        data object Retry : Attempt

        /** The model can't be used. */
        data object Failed : Attempt
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun attempt(waiting: Waiting, fingerprint: String, loadModel: Boolean): Attempt {
        val extractor = (if (loadModel) model.extractor() else model.loadedExtractor()) ?: return Attempt.Failed
        val started = nanoTime()
        return try {
            val answer = Answer(extractor.extract(waiting.request))
            record(waiting, fingerprint, answer.extraction, started)
            Attempt.Read(answer)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (model.failedWhileRunning(e)) Attempt.Retry else Attempt.Failed
        }
    }

    private suspend fun record(waiting: Waiting, fingerprint: String, fresh: LlmExtraction?, started: Long) {
        val millis = (nanoTime() - started) / NANOS_PER_MILLI
        fresh?.let { answers.save(waiting.id, fingerprint, ExtractionJson.print(it)) }
        holder.modelQueue {
            it.copy(
                read = it.read + 1,
                noAnswer = it.noAnswer + if (fresh == null) 1 else 0,
                modelMillis = it.modelMillis + millis,
                modelTurns = it.modelTurns + 1,
                lastMillis = millis,
            )
        }
    }

    private suspend fun apply(waiting: Waiting, answer: LlmExtraction?) = gate.write {
        withContext(workDispatcher) {
            val current = session()
            if (current !== waiting.session) return@withContext
            val result = current.applyModelAnswer(waiting.id, answer)
            refreshWaiting()
            val ledgerChanged = result is IngestResult.Accepted && current.kind != SessionKind.RESTORED
            if (ledgerChanged) holder.rebuild(current) else holder.publish(current)
        }
    }

    /** A stored answer counts for the same message text, model file and prompt only. */
    private fun fingerprint(request: ExtractionRequest): String {
        val message = request.message
        return ExtractionPrompts.sha256(listOf(model.version, message.sender, message.body).joinToString("\u0000"))
    }

    companion object {
        /**
         * How far back the model reads: this month, the last two and a little more, which is what
         * Home, the month's review and most questions look at.
         */
        val MAX_AGE = 92.days

        private const val NANOS_PER_MILLI = 1_000_000L

        /** Tries per message: one more after the model's process was killed under it (#287). */
        private const val ATTEMPTS = 2
    }
}

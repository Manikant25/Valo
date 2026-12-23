package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionCancelledException
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.ai.llm.Token
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * The sessions open on one loaded engine, so unloading can close them before the engine. A
 * session stays here until its native conversation is freed, not just until its close starts: an
 * unload that races a close (the app closes its parent session and unloads right after, and the
 * model's process runs both at once) must wait for that close too, or the engine is freed under
 * it (#162). A conversation created after [closeAll] is closed at once (while the engine is still
 * alive) and the caller gets an [IllegalStateException].
 */
internal class OpenSessions(private val ioDispatcher: CoroutineDispatcher, private val cancelTimeoutMillis: Long) {
    private val sessions = LinkedHashSet<LiteRtSession>()
    private var closed = false

    fun adopt(conversation: NativeConversation, options: SessionOptions): LiteRtSession {
        val session = LiteRtSession(conversation, options, this, ioDispatcher, cancelTimeoutMillis)
        val added = synchronized(this) { !closed && sessions.add(session) }
        if (!added) {
            conversation.close()
            throw IllegalStateException("Model was unloaded")
        }
        return session
    }

    /** [session]'s conversation is freed. */
    @Synchronized
    fun remove(session: LiteRtSession) {
        sessions -= session
    }

    /**
     * Stops accepting sessions and hands back every one whose conversation isn't freed yet,
     * including those already closing, for the caller to shut down (which waits for them).
     */
    @Synchronized
    fun closeAll(): List<LiteRtSession> {
        closed = true
        return sessions.toList()
    }

    @get:Synchronized
    val size: Int get() = sessions.size
}

/**
 * An [LlmSession] on a LiteRT-LM conversation. One native operation runs at a time: a second
 * [generate] (or a [fork] or [tokenCount]) while a turn is running throws [IllegalStateException].
 * A turn counts as running until the runtime's own completion callback, not until the flow ends:
 * after a cancel the runtime may still be decoding, and closing under it isn't safe.
 *
 * A cancel can't be undone in LiteRT-LM 0.20.1: every later turn on the conversation, and on any
 * clone of it, fails at once with `CancellationException: Task cancelled` (#72, Fold4 engine
 * checks). So once a turn is cancelled the session is [SessionState.Cancelled]: [generate], [fork]
 * and [tokenCount] throw [SessionCancelledException] and never reach the runtime. Only [close]
 * still works (see [LlmSession] for the fork-per-question pattern).
 */
internal class LiteRtSession(
    private val conversation: NativeConversation,
    private val options: SessionOptions,
    private val owner: OpenSessions,
    private val ioDispatcher: CoroutineDispatcher,
    private val cancelTimeoutMillis: Long,
) : LlmSession {

    private class Operation(val name: String) {
        val finished = CompletableDeferred<Unit>()
    }

    private sealed interface TurnEvent {
        class Text(val text: String) : TurnEvent

        data object Done : TurnEvent

        class Failed(val error: Throwable) : TurnEvent
    }

    private val running = AtomicReference<Operation?>(null)
    private val closed = AtomicBoolean(false)
    private val cancelled = AtomicBoolean(false)

    /** Completed once the conversation is freed, so every [shutdown] can wait for the first one. */
    private val freed = CompletableDeferred<Unit>()

    /** Guards the conversation's handle: a stats read never runs while it is being freed. */
    private val handle = Any()

    override val state: SessionState
        get() = when {
            closed.get() -> SessionState.Closed
            cancelled.get() -> SessionState.Cancelled
            running.get() != null -> SessionState.Busy
            else -> SessionState.Ready
        }

    override fun generate(prompt: String, options: GenerationOptions): Flow<Token> {
        check(options.jsonSchema == null || this.options.constrainedOutput) {
            "jsonSchema needs a session opened with SessionOptions(constrainedOutput = true)"
        }
        // Fails here for a session that is already unusable, and again on collection for one that
        // became unusable after the flow was made.
        checkUsable()
        return flow {
            val turn = begin(GENERATE)
            val events = Channel<TurnEvent>(Channel.UNLIMITED)
            val callback = object : NativeTurnCallback {
                override fun onText(text: String) {
                    events.trySend(TurnEvent.Text(text))
                }

                // The turn ends before the collector hears of it, so the session is idle by then.
                override fun onDone() {
                    end(turn)
                    events.trySend(TurnEvent.Done)
                }

                override fun onError(error: Throwable) {
                    // A runtime cancel, ours or not, leaves the conversation unable to run turns.
                    if (error is CancellationException) cancelled.set(true)
                    end(turn)
                    events.trySend(TurnEvent.Failed(error))
                }
            }
            runCatching { conversation.send(prompt, options, callback) }
                .onFailure { end(turn) }
                .getOrThrow()
            try {
                for (event in events) {
                    when (event) {
                        is TurnEvent.Text -> if (event.text.isNotEmpty()) emit(Token(event.text))

                        TurnEvent.Done -> break

                        // A cancel arrives as CancellationException, so a collector cancelled
                        // under an unload is cancelled too.
                        is TurnEvent.Failed -> throw event.error
                    }
                }
            } finally {
                // The collector stopped early (cancelled, or took only what it needed): stop the
                // runtime and wait for it to confirm, so the session is idle when the flow ends.
                if (!turn.finished.isCompleted) withContext(NonCancellable) { cancelAndWait(turn) }
            }
        }.flowOn(ioDispatcher)
    }

    override suspend fun fork(): LlmSession = withContext(ioDispatcher) {
        // The copy is registered inside the operation, so an unload waiting for this session to
        // go idle can't close the engine while the copy is being created or closed.
        exclusive("fork") { owner.adopt(conversation.clone(), options) }
    }

    override suspend fun tokenCount(): Int = withContext(ioDispatcher) {
        exclusive("tokenCount") { conversation.tokenCount() }
    }

    override fun lastStats(): GenerationStats? = synchronized(handle) {
        // Under the handle's lock: a close on another thread (an unload) can't free the
        // conversation while the runtime reads it.
        if (closed.get() || cancelled.get()) null else conversation.stats()
    }

    /** Closes the session, cancelling a running turn first; blocks until the runtime confirms. */
    override fun close() = runBlocking { shutdown() }

    /**
     * Cancels a running turn, waits for the runtime to confirm (up to the cancel timeout), then
     * frees the conversation. Safe to call more than once and from several threads: a later call
     * returns only once the first one has freed the conversation, so an unload never closes the
     * engine under a close still in progress.
     */
    suspend fun shutdown() {
        if (!closed.compareAndSet(false, true)) {
            withContext(NonCancellable) { freed.await() }
            return
        }
        try {
            // A turn is cancelled; a fork or token count is short, so it is only waited for.
            running.get()?.let { withContext(NonCancellable) { cancelAndWait(it) } }
            // If the runtime never confirmed, closing is a risk either way; holding the
            // conversation would also keep the engine (gigabytes) alive, so close it.
            synchronized(handle) { conversation.close() }
        } finally {
            // Only now may the engine go: the conversation is freed (or its close failed).
            owner.remove(this)
            freed.complete(Unit)
        }
    }

    private suspend fun cancelAndWait(operation: Operation) {
        if (operation.name == GENERATE) {
            // Set before the native call: if the turn ended just before it, the cancel may still stick.
            cancelled.set(true)
            runCatching { conversation.cancel() }
        }
        withTimeoutOrNull(cancelTimeoutMillis) { operation.finished.await() }
    }

    private inline fun <T> exclusive(name: String, block: () -> T): T {
        val operation = begin(name)
        try {
            return block()
        } finally {
            end(operation)
        }
    }

    private fun checkUsable() {
        check(!closed.get()) { "Session is closed" }
        if (cancelled.get()) throw SessionCancelledException()
    }

    private fun begin(name: String): Operation {
        checkUsable()
        val operation = Operation(name)
        val busy = !running.compareAndSet(null, operation)
        check(!busy) {
            "Can't $name: a ${running.get()?.name} is still running on this session. " +
                "Run one turn at a time; finish or cancel the running one first."
        }
        // A close that started between the check above and the registration didn't see this
        // operation and won't wait for it, so it must not reach the runtime. (Close sets closed
        // before it reads running, so one of the two always sees the other.)
        if (closed.get()) {
            end(operation)
            checkUsable()
        }
        return operation
    }

    private fun end(operation: Operation) {
        if (running.compareAndSet(operation, null)) operation.finished.complete(Unit)
    }

    private companion object {
        const val GENERATE = "generate"
    }
}

package com.manikant.valo.ai.llm.litertlm

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.SessionOptions
import java.util.Collections
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Native calls in the order they happened, across the engine and its conversations. */
internal class NativeLog {
    private val entries = Collections.synchronizedList(mutableListOf<String>())

    fun add(entry: String) {
        entries += entry
    }

    fun snapshot(): List<String> = synchronized(entries) { entries.toList() }
}

/**
 * Stands in for LiteRT-LM. Backends in [failing] throw on init. Callbacks arrive on their own
 * thread, as they do from the runtime.
 */
internal class FakeNativeEngineFactory(
    private val failing: Set<LiteRtBackend> = emptySet(),
    val log: NativeLog = NativeLog(),
    private val conversationSetup: (FakeConversation) -> Unit = {},
) : NativeEngineFactory {
    val engines = mutableListOf<FakeEngine>()

    override fun create(candidate: BackendFallback.Candidate): NativeEngine {
        if (candidate.backend in failing) error("${candidate.backend} init failed")
        return FakeEngine(log, conversationSetup).also { engines += it }
    }
}

internal class FakeEngine(private val log: NativeLog, private val conversationSetup: (FakeConversation) -> Unit) :
    NativeEngine {
    private var nextId = 0
    val conversations = mutableListOf<FakeConversation>()
    var closed = false
        private set

    override fun createConversation(options: SessionOptions): NativeConversation = newConversation()

    fun newConversation(): FakeConversation {
        check(!closed) { "engine closed" }
        return FakeConversation("c${nextId++}", this, log).also(conversationSetup).also { conversations += it }
    }

    override fun close() {
        closed = true
        log.add("engine closed")
    }
}

/**
 * A conversation whose turns the test drives. With [autoReply] set, a turn streams those pieces
 * and finishes on its own; otherwise it stays running until [finish] or a cancel.
 *
 * Like LiteRT-LM 0.20.1 on the Fold4 (#72), a cancel can't be undone: once [cancel] is called,
 * every later turn on this conversation, and on any clone made from it after, fails at once with
 * `onError(CancellationException("Task cancelled"))`. Clones made before the cancel still work.
 *
 * [send], [cancel] and the end of a turn are atomic with each other (one lock), and [awaitStarted]
 * is released only once [send] has decided how the turn runs. So a cancel that a test makes after
 * [awaitStarted] always lands on the running turn, never on the send still in progress (#152).
 */
internal class FakeConversation(val id: String, private val engine: FakeEngine, private val log: NativeLog) :
    NativeConversation {
    @Volatile
    var autoReply: List<String>? = listOf("Hello", " there")

    /** Whether a cancel is confirmed by the runtime (with `onError(CancellationException)`). */
    @Volatile
    var confirmsCancel = true

    /**
     * Hold a cancel's confirmation until the test calls [confirmCancel], so it can check what
     * happens while the runtime is still stopping. Off: confirmed at once, on its own thread.
     */
    @Volatile
    var holdCancelConfirm = false

    /**
     * Hold [close] inside the runtime until the test calls [releaseClose], so it can check what
     * happens while a conversation is being freed on another thread (#162).
     */
    @Volatile
    var holdClose = false

    private val lock = Any()

    @Volatile
    var tokens = 0

    @Volatile
    var cancels = 0
        private set

    /** Set by [cancel] and never cleared, as in the runtime. */
    @Volatile
    var cancelled = false
        private set

    @Volatile
    var closed = false
        private set

    /** The running turn's callback; guarded by [lock]. */
    private var callback: NativeTurnCallback? = null
    private val started = CountDownLatch(1)
    private val cancelRequested = CountDownLatch(1)
    private val cancelConfirmAllowed = CountDownLatch(1)
    private val closeStarted = CountDownLatch(1)
    private val closeAllowed = CountDownLatch(1)

    override fun send(prompt: String, options: GenerationOptions, callback: NativeTurnCallback) {
        val (alreadyCancelled, reply) = synchronized(lock) {
            check(!closed) { "Conversation is not alive." }
            log.add("$id send")
            this.callback = callback
            if (!cancelled) tokens += prompt.length
            cancelled to autoReply
        }
        when {
            alreadyCancelled -> thread { finishTurn { it.onError(CancellationException(TASK_CANCELLED)) } }

            reply != null -> thread {
                reply.forEach(callback::onText)
                finishTurn { it.onDone() }
            }
        }
        // Last, so a test waiting for the turn can't act before send has decided how it runs.
        started.countDown()
    }

    /** Waits until a turn has been sent. */
    fun awaitStarted() = check(started.await(AWAIT_SECONDS, TimeUnit.SECONDS)) { "no turn started" }

    /** Waits until [cancel] has been called. */
    fun awaitCancelRequested() = check(cancelRequested.await(AWAIT_SECONDS, TimeUnit.SECONDS)) { "no cancel requested" }

    /** Lets a cancel held by [holdCancelConfirm] be confirmed. */
    fun confirmCancel() = cancelConfirmAllowed.countDown()

    /** Waits until [close] has been called (and, with [holdClose], is held). */
    fun awaitCloseStarted() = check(closeStarted.await(AWAIT_SECONDS, TimeUnit.SECONDS)) { "no close started" }

    /** Lets a close held by [holdClose] go on. */
    fun releaseClose() = closeAllowed.countDown()

    fun emit(text: String) = checkNotNull(synchronized(lock) { callback }).onText(text)

    fun finish() = finishTurn { it.onDone() }

    fun fail(error: Throwable) = finishTurn { it.onError(error) }

    override fun cancel() {
        val turnRunning = synchronized(lock) {
            check(!closed) { "Conversation is not alive." }
            cancels++
            cancelled = true
            log.add("$id cancel")
            callback != null
        }
        cancelRequested.countDown()
        if (confirmsCancel && turnRunning) {
            thread {
                if (holdCancelConfirm) {
                    check(cancelConfirmAllowed.await(AWAIT_SECONDS, TimeUnit.SECONDS)) { "cancel never confirmed" }
                }
                finishTurn {
                    log.add("$id cancel confirmed")
                    it.onError(CancellationException(TASK_CANCELLED))
                }
            }
        }
    }

    /** Ends the running turn with [end], once: a turn that already ended is left alone. */
    private fun finishTurn(end: (NativeTurnCallback) -> Unit) {
        val current = synchronized(lock) { callback.also { callback = null } } ?: return
        end(current)
    }

    override fun clone(): NativeConversation {
        val (tokens, cancelled) = synchronized(lock) {
            check(!closed) { "Conversation is not alive." }
            log.add("$id clone")
            tokens to cancelled
        }
        return engine.newConversation().also {
            it.tokens = tokens
            it.cancelled = cancelled
        }
    }

    override fun tokenCount(): Int = tokens

    override fun stats(): GenerationStats? = null

    override fun close() {
        closeStarted.countDown()
        if (holdClose) check(closeAllowed.await(AWAIT_SECONDS, TimeUnit.SECONDS)) { "close never released" }
        closeNow()
    }

    private fun closeNow() = synchronized(lock) {
        check(!closed) { "Conversation is closed already." }
        check(!engine.closed) { "conversation closed after its engine" }
        closed = true
        log.add("$id closed")
    }

    companion object {
        /** The runtime's message for a cancelled turn. */
        const val TASK_CANCELLED = "Task cancelled"

        /** How long a test waits for the fake to reach a point; only a bound for a broken test. */
        const val AWAIT_SECONDS = 10L
    }
}

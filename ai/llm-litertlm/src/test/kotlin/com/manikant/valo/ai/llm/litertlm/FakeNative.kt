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
 */
internal class FakeConversation(val id: String, private val engine: FakeEngine, private val log: NativeLog) :
    NativeConversation {
    var autoReply: List<String>? = listOf("Hello", " there")

    /** Whether a cancel is confirmed by the runtime (with `onError(CancellationException)`). */
    var confirmsCancel = true
    var cancelConfirmDelayMillis = 0L

    var tokens = 0
    var cancels = 0
        private set
    var closed = false
        private set

    private var callback: NativeTurnCallback? = null
    private val started = CountDownLatch(1)

    override fun send(prompt: String, options: GenerationOptions, callback: NativeTurnCallback) {
        check(!closed) { "Conversation is not alive." }
        log.add("$id send")
        this.callback = callback
        tokens += prompt.length
        started.countDown()
        autoReply?.let { pieces ->
            thread {
                pieces.forEach(callback::onText)
                finishTurn { it.onDone() }
            }
        }
    }

    /** Waits until a turn has been sent. */
    fun awaitStarted() = check(started.await(2, TimeUnit.SECONDS)) { "no turn started" }

    fun emit(text: String) = checkNotNull(callback).onText(text)

    fun finish() = finishTurn { it.onDone() }

    fun fail(error: Throwable) = finishTurn { it.onError(error) }

    override fun cancel() {
        check(!closed) { "Conversation is not alive." }
        cancels++
        log.add("$id cancel")
        if (confirmsCancel && callback != null) {
            thread {
                Thread.sleep(cancelConfirmDelayMillis)
                finishTurn {
                    log.add("$id cancel confirmed")
                    it.onError(CancellationException("cancelled"))
                }
            }
        }
    }

    @Synchronized
    private fun finishTurn(end: (NativeTurnCallback) -> Unit) {
        val current = callback ?: return
        callback = null
        end(current)
    }

    override fun clone(): NativeConversation {
        check(!closed) { "Conversation is not alive." }
        log.add("$id clone")
        return engine.newConversation().also { it.tokens = tokens }
    }

    override fun tokenCount(): Int = tokens

    override fun stats(): GenerationStats? = null

    override fun close() {
        check(!closed) { "Conversation is closed already." }
        check(!engine.closed) { "conversation closed after its engine" }
        closed = true
        log.add("$id closed")
    }
}

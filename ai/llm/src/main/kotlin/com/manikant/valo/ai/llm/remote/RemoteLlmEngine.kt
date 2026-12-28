package com.manikant.valo.ai.llm.remote

import com.manikant.valo.ai.llm.GenerationOptions
import com.manikant.valo.ai.llm.GenerationStats
import com.manikant.valo.ai.llm.LlmCapabilities
import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionCancelledException
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.SessionState
import com.manikant.valo.ai.llm.Token
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * An [LlmEngine] whose model runs in another process (APP_SPEC "LLM in a separate process"), so a
 * native crash or an out-of-memory kill there ends the model, not the app. Callers use it like the
 * in-process engine; what changes is what happens when that process dies:
 *
 * - every running call fails at once with [LlmProcessDiedException] (a turn's flow throws it, a
 *   fork or token count too), and nothing waits for a reply that won't come;
 * - the engine is unloaded: sessions are [SessionState.Closed], and their calls, and
 *   [openSession], throw [LlmProcessDiedException] (not "not loaded"), so the owner can tell a
 *   death from a misuse, drop the model and fall back to lite mode;
 * - the connection is closed, so the system doesn't restart a crashing process on its own;
 * - the next [load] starts the process again, after the [RestartPolicy]'s wait, and throws
 *   [LlmUnavailableException] once it has died too often. A process that dies while loading is
 *   started again within the same [load] (a backend that crashed in init is skipped next time).
 *   The exception's `diedLoading` says whether the last deaths came while loading, twice or
 *   more in a row: the model can't start here. Otherwise the process was
 *   killed while in use (for memory, say), which passes once the deaths age out of the window.
 *
 * [unload] frees the model and disconnects, so the process can stop and give its memory back. A
 * death while it unloads doesn't count towards the [RestartPolicy]: the model was going anyway.
 *
 * @param loadParams what [LlmRequest.Load] carries: the runtime's config (model path, backends).
 * @param unloadTimeout how long [unload] waits for the process to confirm before disconnecting anyway.
 */
class RemoteLlmEngine(
    private val transport: LlmTransport,
    override val capabilities: LlmCapabilities,
    private val loadParams: Map<String, String> = emptyMap(),
    private val restarts: RestartPolicy = RestartPolicy(),
    private val unloadTimeout: Duration = DEFAULT_UNLOAD_TIMEOUT,
) : LlmEngine {

    /** One connection to the process. Dead once the process ended; never revived. */
    private inner class Link : LlmConnectionListener {
        @Volatile
        var connection: LlmConnection? = null

        @Volatile
        var dead = false

        /** We asked the process to unload: its model is going away, so a death now isn't a failure. */
        @Volatile
        var unloading = false

        val calls = ConcurrentHashMap<Long, Channel<LlmReply>>()

        override fun onReply(reply: LlmReply) {
            calls[reply.callId]?.trySend(reply)
        }

        override fun onDeath(reason: String) = died(this)

        /** Sends [build]'s request with a fresh call id and returns the channel its replies arrive on. */
        fun start(build: (Long) -> LlmRequest): Call {
            val id = nextId()
            val replies = Channel<LlmReply>(Channel.UNLIMITED)
            calls[id] = replies
            // Checked after registering, so a death that came in between still fails this call.
            if (dead) {
                calls.remove(id)
                throw LlmProcessDiedException()
            }
            try {
                checkNotNull(connection) { "Not connected" }.send(build(id))
            } catch (e: IllegalStateException) {
                calls.remove(id)
                throw e
            }
            return Call(this, id, replies)
        }

        /** Sends a request that needs no reply; a dead process needs none either. */
        fun post(request: LlmRequest) {
            if (!dead) runCatching { connection?.send(request) }
        }

        fun disconnect() {
            runCatching { connection?.close() }
        }
    }

    private class Call(val link: Link, val id: Long, val replies: Channel<LlmReply>) {
        /** The call's one reply; throws what a [LlmReply.Failed] stands for, or the death. */
        suspend fun await(): LlmReply = try {
            val reply = replies.receive()
            if (reply is LlmReply.Failed) throw reply.toException()
            reply
        } finally {
            link.calls.remove(id)
        }
    }

    /** The model loaded in the process behind [link]. Sessions belong to one of these. */
    private class Loaded(val link: Link, val backend: String)

    private val lifecycle = Mutex()
    private val ids = AtomicLong()

    @Volatile
    private var loaded: Loaded? = null

    /** The process died while the model was loaded, and nothing loaded or unloaded since. */
    @Volatile
    private var diedLoaded = false

    /** Deaths while connecting or loading since the model last loaded. */
    @Volatile
    private var loadingDeaths = 0

    override val isLoaded: Boolean get() = loaded != null

    /** The backend the model runs on (`GPU`, `CPU`) while loaded. */
    val backend: String? get() = loaded?.backend

    /** Lets the process start again after it died too often ([RestartPolicy.reset]). */
    fun resetRestarts() = restarts.reset()

    /**
     * Starts the process if needed and loads the model there. Throws [LlmLoadException] when the
     * runtime can't load it (missing, unverified, no backend), [LlmUnavailableException] when the
     * process can't be started or died too often.
     */
    override suspend fun load() = lifecycle.withLock {
        while (loaded == null) {
            val wait = restarts.delayBeforeStart() ?: throw LlmUnavailableException(
                "The model's process stopped ${restarts.recentDeaths} times in ${restarts.window}; " +
                    "not starting it again",
                diedLoading = loadingDeaths >= LOADING_DEATHS,
            )
            if (wait.isPositive()) delay(wait)
            // Null when the process died while connecting or loading: go round again.
            val link = connect()
            val backend = link?.let { loadOn(it) }
            // Under the lock died() takes, so a death right after the reply isn't missed.
            if (link != null && backend != null) synchronized(this) { if (!link.dead) loaded = Loaded(link, backend) }
        }
        diedLoaded = false
        loadingDeaths = 0
    }

    /** Connects; null if the process died while connecting (the death counts against the policy). */
    private suspend fun connect(): Link? {
        val link = Link()
        val connection = transport.connect(link)
        link.connection = connection
        if (link.dead) {
            link.disconnect()
            return null
        }
        return link
    }

    /** Loads on [link]; null if the process died meanwhile. Disconnects unless it loaded. */
    private suspend fun loadOn(link: Link): String? {
        var backend: String? = null
        try {
            backend = (link.start { LlmRequest.Load(it, loadParams) }.await() as LlmReply.Loaded).backend
        } catch (_: LlmProcessDiedException) {
            // Started again by load(), within the restart policy.
        } finally {
            // A failed or cancelled load leaves no process holding memory for nothing.
            if (backend == null) link.disconnect()
        }
        return backend
    }

    override suspend fun unload() = lifecycle.withLock {
        diedLoaded = false
        val current = loaded ?: return@withLock
        loaded = null
        current.link.unloading = true
        try {
            withContext(NonCancellable) {
                withTimeoutOrNull(unloadTimeout) { current.link.start { LlmRequest.Unload(it) }.await() }
            }
        } catch (_: LlmProcessDiedException) {
            // Gone, and its model with it.
        } finally {
            current.link.disconnect()
        }
    }

    override fun close() = runBlocking { unload() }

    override suspend fun openSession(options: SessionOptions): LlmSession {
        val current = current()
        val sessionId = nextId()
        current.link.openOrClose(sessionId) { LlmRequest.OpenSession(it, sessionId, options) }
        return RemoteSession(current, sessionId, options)
    }

    private fun current(): Loaded = loaded ?: run {
        if (diedLoaded) throw LlmProcessDiedException()
        throw IllegalStateException("Model not loaded; call load() first")
    }

    private fun nextId(): Long = ids.incrementAndGet()

    /** Runs an open or fork of [sessionId]; if the caller gives up first, the new session is closed. */
    private suspend fun Link.openOrClose(sessionId: Long, build: (Long) -> LlmRequest) {
        try {
            start(build).await()
        } catch (e: CancellationException) {
            post(LlmRequest.CloseSession(nextId(), sessionId))
            throw e
        }
    }

    /** [link]'s process died: fail its calls, unload, and disconnect so nothing restarts it by itself. */
    private fun died(link: Link) {
        synchronized(link) {
            if (link.dead) return
            link.dead = true
        }
        // A crash while freeing a model we asked to unload (#162) is no reason to give up on
        // the model: the next load starts it again at once.
        if (!link.unloading) restarts.recordDeath()
        val error = LlmProcessDiedException()
        link.calls.values.forEach { it.close(error) }
        link.calls.clear()
        synchronized(this) {
            if (loaded?.link === link) {
                loaded = null
                diedLoaded = true
            } else if (!link.unloading) {
                loadingDeaths++
            }
        }
        link.disconnect()
    }

    /** A conversation held by the process; the client mirrors its state so misuse fails without a round trip. */
    private inner class RemoteSession(
        private val owner: Loaded,
        private val id: Long,
        private val options: SessionOptions,
    ) : LlmSession {
        private val closed = AtomicBoolean(false)
        private val cancelled = AtomicBoolean(false)
        private val busy = AtomicBoolean(false)

        @Volatile
        private var stats: GenerationStats? = null

        private val gone: Boolean get() = closed.get() || loaded !== owner

        override val state: SessionState
            get() = when {
                gone -> SessionState.Closed
                cancelled.get() -> SessionState.Cancelled
                busy.get() -> SessionState.Busy
                else -> SessionState.Ready
            }

        override fun generate(prompt: String, options: GenerationOptions): Flow<Token> {
            check(options.jsonSchema == null || this.options.constrainedOutput) {
                "jsonSchema needs a session opened with SessionOptions(constrainedOutput = true)"
            }
            checkUsable()
            return flow {
                exclusive {
                    val call = owner.link.start { LlmRequest.Generate(it, id, prompt, options) }
                    var ended = false
                    try {
                        for (reply in call.replies) {
                            when (reply) {
                                is LlmReply.Text -> if (reply.text.isNotEmpty()) emit(Token(reply.text))

                                is LlmReply.Finished -> {
                                    ended = true
                                    stats = reply.stats
                                    break
                                }

                                else -> {
                                    ended = true
                                    throw failure(reply)
                                }
                            }
                        }
                    } finally {
                        owner.link.calls.remove(call.id)
                        // The collector stopped early, or the process died: either way this
                        // conversation can't run turns any more (see LlmSession).
                        if (!ended) {
                            cancelled.set(true)
                            owner.link.post(LlmRequest.Cancel(call.id))
                        }
                    }
                }
            }
        }

        private fun failure(reply: LlmReply): Exception {
            if (reply !is LlmReply.Failed) return IllegalStateException("Unexpected reply to a turn")
            if (reply.error == RemoteError.SESSION_CANCELLED) cancelled.set(true)
            return reply.toException()
        }

        override suspend fun fork(): LlmSession = exclusive {
            val newId = nextId()
            owner.link.openOrClose(newId) { LlmRequest.Fork(it, id, newId) }
            RemoteSession(owner, newId, options)
        }

        override suspend fun tokenCount(): Int = exclusive {
            (owner.link.start { LlmRequest.TokenCount(it, id) }.await() as LlmReply.Count).value
        }

        override fun lastStats(): GenerationStats? = if (gone || cancelled.get()) null else stats

        /** Closes it in the process (which cancels a running turn there); doesn't wait. */
        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            if (loaded === owner) owner.link.post(LlmRequest.CloseSession(nextId(), id))
        }

        private fun checkUsable() {
            if (owner.link.dead) throw LlmProcessDiedException()
            check(!gone) { "Session is closed" }
            if (cancelled.get()) throw SessionCancelledException()
        }

        private inline fun <T> exclusive(block: () -> T): T {
            checkUsable()
            check(busy.compareAndSet(false, true)) { "Another operation is running on this session" }
            try {
                return block()
            } finally {
                busy.set(false)
            }
        }
    }

    private companion object {
        val DEFAULT_UNLOAD_TIMEOUT = 15.seconds

        /** Deaths in a row while loading that mean the model can't start, not that it was killed. */
        const val LOADING_DEATHS = 2
    }
}

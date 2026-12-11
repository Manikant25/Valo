package com.manikant.valo.spikes.llmbench

import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.SessionOptions
import com.manikant.valo.ai.llm.litertlm.LiteRtBackend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.serialization.Serializable
import java.util.concurrent.atomic.AtomicInteger

/** Unloading the engine while a turn is being cancelled, or is still running. */
@Serializable
data class UnloadProbe(
    val mode: String,
    val chunksBeforeUnload: Int,
    val unloadMs: Double,
    /** How the collector ended: "cancelled", "completed", or the error it got. */
    val collectorOutcome: String,
    val error: String?,
)

/**
 * A turn cancelled on a fork of a session with the system prompt read in (as the app asks
 * questions): what still works afterwards. Each field is "ok" or the error.
 */
@Serializable
data class ForkCancelProbe(
    val chunksAtCancel: Int,
    /** The cancelled fork itself. */
    val cancelledFork: String,
    /** The parent the fork was made from. */
    val parent: String,
    /** A new fork of that parent. */
    val newFork: String,
    /** A new session on the same engine. */
    val newSession: String,
)

@Serializable
data class CancelBackendCheck(
    val backend: String,
    val loadMs: Double,
    val summaries: List<CancelSummary>,
    val reps: List<CancelRep>,
    val forkCancel: ForkCancelProbe?,
    val unloadAfterCancel: UnloadProbe?,
    val unloadDuringTurn: UnloadProbe?,
    val errors: List<String>,
)

/**
 * Cancels a ~256-token answer after the first 5 and 20 streamed chunks, 10 times each, on CPU and
 * GPU. Cancelling the collector makes the engine call `cancelProcess()` and wait for the runtime's
 * callback before the flow ends, so the time from cancel to the collector's end is the runtime's
 * confirmation time (capped by `cancelTimeoutMillis`, 10 s). After each cancel the session's state
 * is recorded, then three short turns in a row and a fork of it are tried. LiteRT-LM 0.20.1 can't
 * undo a cancel, so since #72 the engine marks the session cancelled and these fail at once with
 * `SessionCancelledException`, without reaching the runtime. Once per backend a turn is also
 * cancelled on a fork of a prefilled session, to see whether its parent, a new fork and a new
 * session still work (the app's fork-per-question pattern). Then the engine is unloaded straight
 * after a cancel, and once more in the middle of a turn.
 */
class CancelCheck(private val env: EngineCheckEnv) {

    suspend fun run(): List<CancelBackendCheck> = listOf(LiteRtBackend.Cpu, LiteRtBackend.Gpu).map { backend(it) }

    private suspend fun backend(backend: LiteRtBackend): CancelBackendCheck {
        val errors = mutableListOf<String>()
        val config = env.config(listOf(backend))
        val engine = env.engine(config)
        val loadMs = timeMs { engine.load() }
        val reps = CANCEL_AFTER.flatMap { n -> List(REPS) { cancelRep(engine, n, config.cancelTimeoutMillis) } }
        val summaries = CANCEL_AFTER.map { n -> CancelSummary.of(n, reps.filter { it.afterChunks == n }) }
        env.log("cancel ${backend.label}: $summaries")
        val forkCancel = runCatching { forkCancelProbe(engine) }.onFailure { errors += "fork_cancel: $it" }.getOrNull()
        env.log("fork cancel ${backend.label}: $forkCancel")
        val afterCancel = runCatching { unloadProbe(engine, cancelFirst = true) }
            .onFailure { errors += "unload_after_cancel: $it" }.getOrNull()
        val duringTurn = runCatching {
            env.engine(env.config(listOf(backend))).let { fresh ->
                fresh.load()
                unloadProbe(fresh, cancelFirst = false)
            }
        }.onFailure { errors += "unload_during_turn: $it" }.getOrNull()
        env.log("unload ${backend.label}: $afterCancel / $duringTurn")
        return CancelBackendCheck(backend.label, loadMs, summaries, reps, forkCancel, afterCancel, duringTurn, errors)
    }

    private suspend fun cancelRep(engine: LlmEngine, afterChunks: Int, timeoutMs: Long): CancelRep = coroutineScope {
        val errors = mutableListOf<String>()
        engine.openSession().use { session ->
            val chunks = AtomicInteger()
            val reached = CompletableDeferred<Unit>()
            val turn = launch {
                runCatching {
                    session.generate(env.assets.decodePrompt, LlmBench.longAnswer).collect {
                        if (chunks.incrementAndGet() >= afterChunks) reached.complete(Unit)
                    }
                }.onFailure { if (it !is CancellationException) errors += "generate: $it" }
            }
            awaitEither(reached, turn)
            val atCancel = chunks.get()
            val cancelMs = timeMs { turn.cancelAndJoin() }
            val state = session.state
            val followUps = List(FOLLOW_UPS) { i -> outcome("follow_up_$i", errors) { shortTurn(session) } }
            val fork = outcome("fork_after_cancel", errors) { session.fork().use { shortTurn(it) } }
            CancelRep(
                afterChunks = afterChunks,
                chunksAtCancel = atCancel,
                cancelToEndMs = cancelMs,
                // The flow ends when the runtime confirms the cancel, or at the timeout if it doesn't.
                idleAfterCancel = cancelMs < timeoutMs,
                stateAfterCancel = state.name,
                followUpOk = followUps.first() == OK,
                followUps = followUps,
                forkAfterCancel = fork,
                errors = errors,
            )
        }
    }

    private suspend fun forkCancelProbe(engine: LlmEngine): ForkCancelProbe = coroutineScope {
        val errors = mutableListOf<String>()
        val options = SessionOptions(systemPrompt = env.assets.assistantSystemPrompt, prefillSystemPrompt = true)
        engine.openSession(options).use { parent ->
            parent.fork().use { fork ->
                val chunks = AtomicInteger()
                val reached = CompletableDeferred<Unit>()
                val turn = launch {
                    runCatching {
                        fork.generate(env.assets.decodePrompt, LlmBench.longAnswer).collect {
                            if (chunks.incrementAndGet() >= UNLOAD_AFTER) reached.complete(Unit)
                        }
                    }
                }
                awaitEither(reached, turn)
                val atCancel = chunks.get()
                turn.cancelAndJoin()
                ForkCancelProbe(
                    chunksAtCancel = atCancel,
                    cancelledFork = outcome("cancelled_fork", errors) { shortTurn(fork) },
                    parent = outcome("parent", errors) { shortTurn(parent) },
                    newFork = outcome("new_fork", errors) { parent.fork().use { shortTurn(it) } },
                    newSession = outcome("new_session", errors) { engine.openSession().use { shortTurn(it) } },
                )
            }
        }
    }

    /**
     * Starts a turn and, after [UNLOAD_AFTER] chunks, unloads [engine]: right after cancelling the
     * collector ([cancelFirst]), or with the collector still waiting for text.
     */
    private suspend fun unloadProbe(engine: LlmEngine, cancelFirst: Boolean): UnloadProbe = coroutineScope {
        val session: LlmSession = engine.openSession()
        val chunks = AtomicInteger()
        val reached = CompletableDeferred<Unit>()
        var outcome = "running"
        val turn = launch {
            outcome = runCatching {
                session.generate(env.assets.decodePrompt, LlmBench.longAnswer).collect {
                    if (chunks.incrementAndGet() >= UNLOAD_AFTER) reached.complete(Unit)
                }
            }.fold(
                onSuccess = { "completed" },
                onFailure = { if (it is CancellationException) "cancelled: $it" else "error: $it" },
            )
        }
        awaitEither(reached, turn)
        val atUnload = chunks.get()
        if (cancelFirst) turn.cancel()
        val unload = runCatching { timeMs { engine.unload() } }
        turn.join()
        // Closing a session after its engine was unloaded must be a no-op.
        val close = runCatching { session.close() }
        UnloadProbe(
            mode = if (cancelFirst) "unload_right_after_cancel" else "unload_during_turn",
            chunksBeforeUnload = atUnload,
            unloadMs = unload.getOrDefault(-1.0),
            collectorOutcome = outcome,
            error = listOfNotNull(unload.exceptionOrNull(), close.exceptionOrNull()).joinToString().ifEmpty { null },
        )
    }

    private suspend fun shortTurn(session: LlmSession) = session.generate("Say OK.", LlmBench.short).collect { }

    /** [OK], or the error [block] threw (also added to [errors]). */
    private inline fun outcome(label: String, errors: MutableList<String>, block: () -> Unit): String =
        runCatching(block).fold(onSuccess = { OK }, onFailure = { "$it".also { e -> errors += "$label: $e" } })

    /** Waits until [reached] completes or [turn] ends (a reply shorter than asked for). */
    private suspend fun awaitEither(reached: CompletableDeferred<Unit>, turn: Job) = select {
        reached.onAwait { }
        turn.onJoin { }
    }

    private companion object {
        val CANCEL_AFTER = listOf(5, 20)
        const val REPS = 10
        const val UNLOAD_AFTER = 5
        const val FOLLOW_UPS = 3
    }
}

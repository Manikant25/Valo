package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.remote.LlmProcessDiedException
import com.manikant.valo.ai.llm.remote.LlmUnavailableException
import com.manikant.valo.domain.ingest.llm.LlmExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Duration

/**
 * Owns the on-device model for the pipeline and the assistant: loads it when there is work, says
 * whether the app is in lite mode ([status]) and why, and frees it when the work is done. Nothing
 * here throws to the caller: a model that can't be used means templates only.
 *
 * A load that failed isn't tried again in this process until [retry] (a GPU init that crashed or
 * a file that doesn't verify won't fix itself); a missing file is looked for again on every
 * [extractor] call, so pushing it makes the next backfill use it.
 *
 * When the model runs in its own process and that process dies ([LlmProcessDiedException]: a
 * native crash, or the system killed it for memory), the call that was running fails and the
 * model is dropped, but that isn't a lasting failure: the next [extractor] or [engine] call loads
 * it again in a new process, and [modelLost] says so until it has (the chat shows "getting ready
 * again", not "waking up"). The same goes for a call that finds the model gone from under it (a
 * death another caller already handled). The engine limits how often (`RestartPolicy`): past that,
 * a process that kept dying while it loaded means the model can't start here (lite mode until
 * [retry]), while one killed again and again while in use only pauses the model until those
 * deaths age out, and the next call tries again (#287).
 */
@Suppress("TooManyFunctions") // One function per thing the shared model's owner does.
class ExtractionModelHost(
    private val model: ExtractionModel,
    prompts: ExtractionPromptSource,
    private val ioDispatcher: CoroutineDispatcher,
    private val timeout: Duration = OnDeviceLlmExtractor.DEFAULT_TIMEOUT,
) {
    /** Read on first use, off the main thread. */
    private val texts: ExtractionPrompts? by lazy { prompts.read() }

    /** [ModelStatus.Unloaded] until the first [refresh] or [extractor] call has looked for the file. */
    private val mutableStatus = MutableStateFlow<ModelStatus>(ModelStatus.Unloaded)
    val status: StateFlow<ModelStatus> = mutableStatus.asStateFlow()

    private val lock = Mutex()
    private var loaded: LoadedExtractionModel? = null
    private var extractor: OnDeviceLlmExtractor? = null

    /** [extractor] as callers get it: giving way to chat questions ([ChatFirstExtractor], #282). */
    private var shared: LlmExtractor? = null
    private var failed: LiteReason? = null

    /** Uses of the model running now ([inUse]): chat questions, which extraction gives way to. */
    private val users = MutableStateFlow(0)

    /** The model's process died (or the model went away) since it last loaded. */
    @Volatile
    private var lost = false

    /**
     * Hears each message's extraction times (#298). Perf runs set it; the app leaves it silent.
     * Read at every extraction, so setting it reaches an extractor that already exists.
     */
    @Volatile
    var timings: ExtractionTimingSink = ExtractionTimingSink.NONE

    /** The answer cache's key part for this model and prompt. */
    val version: String get() = model.version + "/" + (texts?.version ?: "none")

    /** Looks for the model file again and updates [status]; doesn't load it. */
    suspend fun refresh() = lock.withLock {
        if (loaded == null) {
            mutableStatus.value = failed?.let { ModelStatus.Lite(it) } ?: withContext(ioDispatcher) { initialStatus() }
        }
    }

    /** The extractor if the model is loaded now; never loads it. */
    fun loadedExtractor(): LlmExtractor? = shared?.takeIf { loaded?.engine?.isLoaded == true }

    /** The extractor, loading the model first if needed; `null` in lite mode. */
    suspend fun extractor(): LlmExtractor? = lock.withLock {
        shared ?: loadLocked()?.let { model ->
            val onDevice = OnDeviceLlmExtractor(
                model.engine,
                checkNotNull(texts),
                ioDispatcher,
                timeout,
                timings = { timings.extraction(it) },
            )
            extractor = onDevice
            ChatFirstExtractor(onDevice, users).also { shared = it }
        }
    }

    /**
     * The loaded model itself, loading it first if needed; `null` in lite mode. The assistant
     * shares it with extraction, so only one copy is ever in memory; [unload] frees it for both.
     */
    suspend fun engine(): LlmEngine? = lock.withLock { loadLocked()?.engine }

    /** The model if it is loaded now; never loads it. */
    val loadedEngine: LlmEngine? get() = loaded?.engine?.takeIf { it.isLoaded }

    /**
     * The model was loaded but went away without being unloaded: its process died (killed for
     * memory, say), idle or in use. The next [engine] or [extractor] call loads it again, or a
     * caller holding the engine does (the chat's engine loads it itself); either ends this.
     */
    val modelLost: Boolean
        get() {
            val engine = loaded?.engine
            return engine?.isLoaded != true && (lost || engine != null)
        }

    /** The loaded model, loading it if it isn't; `null` in lite mode. Call under [lock]. */
    @Suppress("TooGenericExceptionCaught") // Any load error means lite mode, never a crash.
    private suspend fun loadLocked(): LoadedExtractionModel? {
        // The model's process died while idle (its engine unloaded itself): forget it, so it loads again.
        if (loaded?.engine?.isLoaded == false) {
            extractor?.let { withContext(ioDispatcher) { it.close() } }
            extractor = null
            shared = null
            loaded = null
            lost = true
        }
        val current = loaded
        val reason = if (current != null) null else failed ?: withContext(ioDispatcher) { liteReason() }
        return when {
            current != null -> current

            reason != null -> {
                mutableStatus.value = ModelStatus.Lite(reason)
                null
            }

            else -> try {
                mutableStatus.value = ModelStatus.Loading
                withContext(ioDispatcher) { model.load() }.also {
                    loaded = it
                    lost = false
                    mutableStatus.value = ModelStatus.Ready(it.backend)
                }
            } catch (e: CancellationException) {
                mutableStatus.value = ModelStatus.Unloaded
                throw e
            } catch (e: LlmUnavailableException) {
                unavailable(e)
            } catch (e: ModelUnavailableException) {
                fail(e.reason)
            } catch (e: Exception) {
                fail(LiteReason.LoadFailed(describe(e)))
            } catch (e: LinkageError) {
                // The runtime's native library didn't load on this device.
                fail(LiteReason.LoadFailed(describe(e)))
            }
        }
    }

    /**
     * The model's process can't be started now. When it kept dying while loading, the model can't
     * start here: lite mode until [retry]. When it was killed again and again while in use, or was
     * slow to start, that's not this phone's fault: not remembered, so the next call tries again
     * (the engine says when it may).
     */
    private fun unavailable(error: LlmUnavailableException): LoadedExtractionModel? {
        if (error.diedLoading) return fail(LiteReason.LoadFailed(describe(error)))
        mutableStatus.value = ModelStatus.Unloaded
        return null
    }

    /**
     * The model failed while running: unload it and stay in lite mode until [retry]. If its process
     * died, or the model was already gone when the call failed (another caller saw the death and
     * unloaded it), only unload it: the next call starts a new one (within the engine's restart
     * limit). True in that case, when asking again on a new process may work.
     */
    suspend fun failedWhileRunning(error: Throwable): Boolean {
        val gone = error.isProcessDeath() || lock.withLock { loaded?.engine?.isLoaded != true }
        unload()
        if (gone) {
            lost = true
        } else {
            lock.withLock { fail(LiteReason.LoadFailed(describe(error))) }
        }
        return gone
    }

    /** Frees the model's memory; the next [extractor] call loads it again. */
    suspend fun unload() = lock.withLock { unloadLocked() }

    /**
     * Runs [block], a use of the model (a chat question), so that [unloadIfUnused] leaves the model
     * alone until it ends, and extraction waits for it: an extraction running when it starts is
     * stopped and read again after it ([ChatFirstExtractor], #282).
     */
    suspend fun <T> inUse(block: suspend () -> T): T {
        users.update { it + 1 }
        try {
            return block()
        } finally {
            users.update { it - 1 }
        }
    }

    /**
     * Frees the model unless something is using it ([inUse]) right now: extraction's queue is done,
     * but a chat question may be running on the same model, and freeing it would break that
     * question's turn and load the model again for it (#287).
     */
    suspend fun unloadIfUnused() = lock.withLock { if (users.value == 0) unloadLocked() }

    @Suppress("TooGenericExceptionCaught") // Unloading is best effort.
    private suspend fun unloadLocked() {
        lost = false
        val current = loaded ?: return
        extractor?.let { withContext(ioDispatcher) { it.close() } }
        extractor = null
        shared = null
        loaded = null
        try {
            withContext(ioDispatcher) { current.engine.unload() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Already gone.
        }
        if (failed == null) mutableStatus.value = ModelStatus.Unloaded
    }

    /** Forgets an earlier failure, so the next [extractor] call tries to load again. */
    suspend fun retry() = lock.withLock {
        failed = null
        model.resetFailures()
        if (loaded == null) mutableStatus.value = withContext(ioDispatcher) { initialStatus() }
    }

    private fun fail(reason: LiteReason): LoadedExtractionModel? {
        failed = reason
        mutableStatus.value = ModelStatus.Lite(reason)
        return null
    }

    // A runtime that can't even say whether the file is there means lite mode.
    @Suppress("TooGenericExceptionCaught")
    private fun liteReason(): LiteReason? {
        val availability = try {
            model.availability()
        } catch (e: Exception) {
            return LiteReason.LoadFailed(describe(e))
        }
        return when {
            texts == null -> LiteReason.NoPrompts
            availability == ModelAvailability.NoRuntime -> LiteReason.NoRuntime
            availability is ModelAvailability.Missing -> LiteReason.Missing(availability.path)
            availability == ModelAvailability.Off -> LiteReason.Off
            else -> null
        }
    }

    private fun initialStatus(): ModelStatus = liteReason()?.let { ModelStatus.Lite(it) } ?: ModelStatus.Unloaded

    private companion object {
        fun Throwable.isProcessDeath(): Boolean =
            generateSequence(this) { it.cause }.take(MAX_CAUSES).any { it is LlmProcessDiedException }

        const val MAX_CAUSES = 8

        /** An error's type and message: runtime errors carry no message text. */
        fun describe(error: Throwable): String =
            listOfNotNull(error::class.simpleName, error.message).joinToString(": ")
    }
}

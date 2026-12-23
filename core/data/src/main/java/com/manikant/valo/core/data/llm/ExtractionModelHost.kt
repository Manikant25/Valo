package com.manikant.valo.core.data.llm

import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.remote.LlmProcessDiedException
import com.manikant.valo.domain.ingest.llm.LlmExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
 * it again in a new process. The engine limits how often (`RestartPolicy`); past that its load
 * fails and the host stays in lite mode until [retry].
 */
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
    private var failed: LiteReason? = null

    /** The answer cache's key part for this model and prompt. */
    val version: String get() = model.version + "/" + (texts?.version ?: "none")

    /** Looks for the model file again and updates [status]; doesn't load it. */
    suspend fun refresh() = lock.withLock {
        if (loaded == null) {
            mutableStatus.value = failed?.let { ModelStatus.Lite(it) } ?: withContext(ioDispatcher) { initialStatus() }
        }
    }

    /** The extractor if the model is loaded now; never loads it. */
    fun loadedExtractor(): LlmExtractor? = extractor?.takeIf { loaded?.engine?.isLoaded == true }

    /** The extractor, loading the model first if needed; `null` in lite mode. */
    suspend fun extractor(): LlmExtractor? = lock.withLock {
        extractor ?: loadLocked()?.let { model ->
            OnDeviceLlmExtractor(model.engine, checkNotNull(texts), ioDispatcher, timeout).also { extractor = it }
        }
    }

    /**
     * The loaded model itself, loading it first if needed; `null` in lite mode. The assistant
     * shares it with extraction, so only one copy is ever in memory; [unload] frees it for both.
     */
    suspend fun engine(): LlmEngine? = lock.withLock { loadLocked()?.engine }

    /** The model if it is loaded now; never loads it. */
    val loadedEngine: LlmEngine? get() = loaded?.engine?.takeIf { it.isLoaded }

    /** The loaded model, loading it if it isn't; `null` in lite mode. Call under [lock]. */
    @Suppress("TooGenericExceptionCaught") // Any load error means lite mode, never a crash.
    private suspend fun loadLocked(): LoadedExtractionModel? {
        // The model's process died while idle (its engine unloaded itself): forget it, so it loads again.
        if (loaded?.engine?.isLoaded == false) {
            extractor?.let { withContext(ioDispatcher) { it.close() } }
            extractor = null
            loaded = null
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
                    mutableStatus.value = ModelStatus.Ready(it.backend)
                }
            } catch (e: CancellationException) {
                mutableStatus.value = ModelStatus.Unloaded
                throw e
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
     * The model failed while running: unload it and stay in lite mode until [retry]. If its process
     * died, only unload it: the next call starts a new one (within the engine's restart limit).
     */
    suspend fun failedWhileRunning(error: Throwable) {
        unload()
        if (error !is LlmProcessDiedException) lock.withLock { fail(LiteReason.LoadFailed(describe(error))) }
    }

    /** Frees the model's memory; the next [extractor] call loads it again. */
    @Suppress("TooGenericExceptionCaught") // Unloading is best effort.
    suspend fun unload() = lock.withLock {
        val current = loaded ?: return@withLock
        extractor?.let { withContext(ioDispatcher) { it.close() } }
        extractor = null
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
        /** An error's type and message: runtime errors carry no message text. */
        fun describe(error: Throwable): String =
            listOfNotNull(error::class.simpleName, error.message).joinToString(": ")
    }
}

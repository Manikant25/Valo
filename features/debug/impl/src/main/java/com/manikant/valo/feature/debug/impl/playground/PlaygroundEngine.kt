package com.manikant.valo.feature.debug.impl.playground

import com.manikant.valo.ai.llm.LlmEngine
import com.manikant.valo.ai.llm.LlmSession
import com.manikant.valo.ai.llm.ModelIntegrityException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Whether the playground's model is in memory. */
internal sealed interface EngineState {
    data object Unloaded : EngineState

    data class Loading(val settings: BackendSettings) : EngineState

    data class Loaded(val model: LoadedModel, val settings: BackendSettings, val loadMs: Long) : EngineState {
        val engine: LlmEngine get() = model.engine
    }

    data class Failed(val settings: BackendSettings, val problem: LoadProblem) : EngineState
}

/** Why a load failed, in terms the model screen can explain. */
internal sealed interface LoadProblem {
    data class ModelMissing(val path: String) : LoadProblem

    data class IntegrityMismatch(
        val expectedBytes: Long,
        val actualBytes: Long,
        val expectedSha256: String,
        /** Null when the size was already wrong, so the file wasn't hashed. */
        val actualSha256: String?,
    ) : LoadProblem

    data class NoBackend(val attempts: List<AttemptReport>) : LoadProblem

    /** The error's type and message; runtime errors never carry message text or model output. */
    data class Other(val detail: String) : LoadProblem
}

/**
 * The one model the playground's screens share. Loading takes seconds and the model takes
 * gigabytes, so it lives outside any screen and runs its work in [scope]; the model screen unloads
 * it when the playground closes.
 */
internal class PlaygroundEngine(
    private val runtime: PlaygroundRuntime,
    private val scope: CoroutineScope,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private val _state = MutableStateFlow<EngineState>(EngineState.Unloaded)
    val state: StateFlow<EngineState> = _state.asStateFlow()

    private val lock = Mutex()

    /** The loaded engine, or null. */
    val engine: LlmEngine? get() = (state.value as? EngineState.Loaded)?.engine

    /** Loads the model with [settings], unloading a model loaded with other settings first. */
    fun load(settings: BackendSettings): Job = scope.launch {
        lock.withLock {
            val current = _state.value
            if (current is EngineState.Loaded && current.settings == settings) return@withLock
            if (current is EngineState.Loaded) {
                _state.value = EngineState.Unloaded
                current.engine.unload()
            }
            _state.value = EngineState.Loading(settings)
            val started = nanoTime()
            _state.value = try {
                val model = runtime.load(settings)
                EngineState.Loaded(model, settings, (nanoTime() - started) / NANOS_PER_MILLI)
            } catch (e: CancellationException) {
                _state.value = EngineState.Unloaded
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                EngineState.Failed(settings, problem(e))
            }
        }
    }

    /** Frees the model; sessions opened on it stop working. */
    fun unload(): Job = scope.launch {
        lock.withLock {
            val current = _state.value
            _state.value = EngineState.Unloaded
            if (current is EngineState.Loaded) current.engine.unload()
        }
    }

    /**
     * Closes [sessions] in this engine's scope, for a screen that is going away. Closing blocks
     * while a running turn is cancelled, so it doesn't run on the main thread.
     */
    fun closeLater(sessions: List<LlmSession>) {
        if (sessions.isNotEmpty()) scope.launch { sessions.forEach { it.close() } }
    }

    private fun problem(error: Exception): LoadProblem = when (error) {
        is ModelIntegrityException -> LoadProblem.IntegrityMismatch(
            expectedBytes = error.expected.sizeBytes,
            actualBytes = error.actualSizeBytes,
            expectedSha256 = error.expected.sha256,
            actualSha256 = error.actualSha256,
        )

        is BackendsFailedException ->
            if (error.attempts.isNotEmpty() && error.attempts.all { it.outcome == AttemptOutcome.ModelMissing }) {
                LoadProblem.ModelMissing(runtime.modelFile.absolutePath)
            } else {
                LoadProblem.NoBackend(error.attempts)
            }

        else -> LoadProblem.Other(describe(error))
    }

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

/** An error's type and message, for the screen; never logged. */
internal fun describe(error: Throwable): String =
    listOfNotNull(error::class.simpleName, error.message).joinToString(": ")

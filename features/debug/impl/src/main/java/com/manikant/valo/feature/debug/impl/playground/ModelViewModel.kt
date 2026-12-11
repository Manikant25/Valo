package com.manikant.valo.feature.debug.impl.playground

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.llm.ModelFileVerifier
import com.manikant.valo.ai.llm.ModelIntegrityException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** The model file as the phone has it. */
internal data class ModelFileStatus(
    val path: String,
    val present: Boolean,
    val sizeBytes: Long?,
    val expectedBytes: Long,
) {
    val sizeMatches: Boolean get() = sizeBytes == expectedBytes
}

/** The SHA-256 check the user started. */
internal sealed interface VerifyState {
    data object Idle : VerifyState

    data object Running : VerifyState

    data class Passed(val ms: Long) : VerifyState

    data class Failed(val problem: LoadProblem, val ms: Long) : VerifyState
}

internal data class ModelUiState(
    val modelName: String,
    val path: String,
    val pushCommand: String,
    /** Null until the file has been looked at. */
    val file: ModelFileStatus? = null,
    val verify: VerifyState = VerifyState.Idle,
    val settings: BackendSettings = BackendSettings(),
    val engine: EngineState = EngineState.Unloaded,
) {
    val busy: Boolean get() = verify == VerifyState.Running || engine is EngineState.Loading
}

/**
 * The playground's model screen: where the file must be and how to push it, a SHA-256 check,
 * the backend choice, and load/unload. Leaving the playground unloads the model.
 */
internal class ModelViewModel(
    private val runtime: PlaygroundRuntime,
    private val engine: PlaygroundEngine,
    private val ioDispatcher: CoroutineDispatcher,
    private val nanoTime: () -> Long = System::nanoTime,
) : ViewModel() {

    private val local = MutableStateFlow(
        ModelUiState(
            modelName = runtime.modelFile.name,
            path = runtime.modelFile.absolutePath,
            pushCommand = pushCommand(runtime),
            settings = (engine.state.value as? EngineState.Loaded)?.settings ?: BackendSettings(),
        ),
    )

    val uiState: StateFlow<ModelUiState> = combine(local, engine.state) { state, engineState ->
        state.copy(engine = engineState)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, local.value)

    init {
        refresh()
    }

    /**
     * Looks at the file again. Creates its folder first: a folder `adb push` makes is not readable
     * by the app, so the folder has to exist before the push.
     */
    fun refresh() {
        viewModelScope.launch { local.value = local.value.copy(file = readFile()) }
    }

    fun setMode(mode: BackendMode) {
        local.value = local.value.copy(settings = local.value.settings.copy(mode = mode))
    }

    fun setSpeculativeDecoding(on: Boolean) {
        local.value = local.value.copy(settings = local.value.settings.copy(speculativeDecoding = on))
    }

    /** Hashes the whole file now, even when it matched before, and reports how long it took. */
    fun verify() {
        if (local.value.verify == VerifyState.Running) return
        local.value = local.value.copy(verify = VerifyState.Running)
        viewModelScope.launch {
            val file = runtime.modelFile
            val started = nanoTime()
            val result = try {
                val present = withContext(ioDispatcher) {
                    runtime.verifiedModels.clear(file.absolutePath)
                    file.isFile
                }
                if (!present) {
                    VerifyState.Failed(LoadProblem.ModelMissing(file.absolutePath), elapsedMs(started))
                } else {
                    ModelFileVerifier(runtime.verifiedModels, ioDispatcher).verify(file, runtime.integrity)
                    VerifyState.Passed(elapsedMs(started))
                }
            } catch (e: ModelIntegrityException) {
                VerifyState.Failed(
                    LoadProblem.IntegrityMismatch(
                        e.expected.sizeBytes,
                        e.actualSizeBytes,
                        e.expected.sha256,
                        e.actualSha256,
                    ),
                    elapsedMs(started),
                )
            } catch (e: IOException) {
                VerifyState.Failed(LoadProblem.Other(describe(e)), elapsedMs(started))
            }
            local.value = local.value.copy(verify = result, file = readFile())
        }
    }

    fun load() {
        engine.load(local.value.settings)
    }

    fun unload() {
        engine.unload()
    }

    /** The model takes gigabytes: closing the playground frees it. */
    override fun onCleared() {
        engine.unload()
    }

    private suspend fun readFile(): ModelFileStatus = withContext(ioDispatcher) {
        val file = runtime.modelFile
        file.parentFile?.mkdirs()
        val present = file.isFile
        ModelFileStatus(
            path = file.absolutePath,
            present = present,
            sizeBytes = if (present) file.length() else null,
            expectedBytes = runtime.integrity.sizeBytes,
        )
    }

    private fun elapsedMs(started: Long) = (nanoTime() - started) / NANOS_PER_MILLI

    private companion object {
        const val NANOS_PER_MILLI = 1_000_000L
    }
}

/** The command that copies the model from the developer's machine (where `push_models.sh` keeps it). */
internal fun pushCommand(runtime: PlaygroundRuntime): String =
    "adb push ~/.cache/valo-models/${runtime.modelFile.name} ${runtime.modelFile.absolutePath}"

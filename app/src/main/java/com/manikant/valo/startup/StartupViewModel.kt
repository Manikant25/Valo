package com.manikant.valo.startup

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs start-up work while the splash screen is visible (APP_SPEC §3).
 *
 * The splash stays up until every [StartupTask] finishes, with a hard cap of [SPLASH_HARD_CAP_MILLIS].
 * After the cap, Home appears anyway and shows placeholder (skeleton) states for anything not ready.
 * Later stages add tasks here: unlocking the database key from the Keystore (S2) and loading the
 * Home snapshot (S3).
 *
 * Guarantees:
 * - Tasks run on [workDispatcher], never on the main thread, and the splash waits for them only
 *   through a cancellable join. A task that blocks its thread still can't hold the splash past the cap;
 *   it keeps running in the background and its result arrives late.
 * - A task that throws is logged (exception type only, never data) and skipped. The splash always clears.
 */
class StartupViewModel(
    private val tasks: List<StartupTask> = emptyList(),
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val log: (String) -> Unit = { Log.w(TAG, it) },
) : ViewModel() {

    private val _isReady = MutableStateFlow(false)

    /** False while the splash screen should stay on screen. */
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    init {
        val work = viewModelScope.launch(workDispatcher) {
            tasks.forEach { task -> runSafely(task) }
        }
        viewModelScope.launch {
            try {
                withTimeoutOrNull(SPLASH_HARD_CAP_MILLIS) { work.join() }
            } finally {
                _isReady.value = true
            }
        }
    }

    // A failing task must never block the splash or crash the app, whatever it throws.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun runSafely(task: StartupTask) {
        try {
            task.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Startup task ${task::class.java.simpleName} failed: ${e::class.java.simpleName}")
        }
    }

    companion object {
        const val SPLASH_HARD_CAP_MILLIS = 1_500L
        private const val TAG = "Startup"
    }
}

/** A piece of work that must finish (or time out) before the first Home frame. */
fun interface StartupTask {
    suspend fun run()
}

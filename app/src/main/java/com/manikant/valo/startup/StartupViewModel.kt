package com.manikant.valo.startup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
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
 * Tasks are `StartupTask` bindings in the Koin graph (see `appModule`), such as reading the display
 * preferences, unlocking the encrypted database and loading the Home snapshot.
 *
 * Guarantees:
 * - Tasks run side by side on [workDispatcher], never on the main thread, and the splash waits for them only
 *   through a cancellable join. A task that blocks its thread still can't hold the splash past the cap;
 *   it keeps running in the background and its result arrives late.
 * - A task that throws is logged (exception type only, never data) and skipped. The splash always clears.
 * - The tasks themselves are made on [workDispatcher] too ([tasks] is called there): making them
 *   makes what they need (the pipeline, the Home repository, the database provider, WorkManager),
 *   and that ran on the main thread in `MainActivity.onCreate`, before the first frame (#243 QA-73).
 *
 * Every dependency comes from Koin with no default values, so the graph test checks all of them.
 */
class StartupViewModel(
    private val tasks: () -> List<StartupTask>,
    private val workDispatcher: CoroutineDispatcher,
    private val logger: StartupLogger,
) : ViewModel() {

    private val _isReady = MutableStateFlow(false)

    /** False while the splash screen should stay on screen. */
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    init {
        // Side by side: tasks are independent, so one slow task never delays the others.
        val work = viewModelScope.launch(workDispatcher) {
            made()?.forEach { task -> launch { runSafely(task) } }
        }
        viewModelScope.launch {
            try {
                withTimeoutOrNull(SPLASH_HARD_CAP_MILLIS) { work.join() }
            } finally {
                _isReady.value = true
            }
        }
    }

    /** The tasks; `null` when making them failed, which is logged and clears the splash like a failed task. */
    @Suppress("TooGenericExceptionCaught") // Whatever a dependency throws as it is made, the splash clears.
    private fun made(): List<StartupTask>? = try {
        tasks()
    } catch (e: Exception) {
        logger.warn("Startup tasks couldn't be made: ${e::class.java.simpleName}")
        null
    }

    // A failing task must never block the splash or crash the app, whatever it throws.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun runSafely(task: StartupTask) {
        try {
            task.run()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Startup task ${task::class.java.simpleName} failed: ${e::class.java.simpleName}")
        }
    }

    companion object {
        const val SPLASH_HARD_CAP_MILLIS = 1_500L
    }
}

/** A piece of work that must finish (or time out) before the first Home frame. */
fun interface StartupTask {
    suspend fun run()
}

/** Where startup failures are reported: Logcat in the app, a list in tests. */
fun interface StartupLogger {
    fun warn(message: String)
}

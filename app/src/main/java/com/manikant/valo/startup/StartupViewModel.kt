package com.manikant.valo.startup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
 */
class StartupViewModel(
    private val tasks: List<StartupTask> = emptyList(),
) : ViewModel() {

    private val _isReady = MutableStateFlow(false)

    /** False while the splash screen should stay on screen. */
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    init {
        viewModelScope.launch {
            withTimeoutOrNull(SPLASH_HARD_CAP_MILLIS) {
                tasks.forEach { it.run() }
            }
            _isReady.value = true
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

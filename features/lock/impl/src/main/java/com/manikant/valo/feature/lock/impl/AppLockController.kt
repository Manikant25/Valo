package com.manikant.valo.feature.lock.impl

import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import com.manikant.valo.feature.lock.api.AppLock
import com.manikant.valo.feature.lock.api.AppLockState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Decides when Valo is locked (L-01, APP_SPEC §3):
 * - On a cold start with app lock on, Valo starts locked.
 * - When the app goes to the background unlocked, the time is noted (on the monotonic clock
 *   [now], so changing the phone's clock can't skip the lock). With the timeout "Immediately"
 *   Valo locks right away, so the screen behind the lock is never drawn again on return.
 * - When it comes back after at least the timeout, it locks.
 * - Turning app lock off unlocks; turning it on leaves the current session unlocked.
 *
 * Time spent in the system's own unlock UI (the screen-lock PIN screen is another app) never
 * counts: background time is only noted while unlocked.
 *
 * It starts reading the setting in [scope] as soon as it is created (when the splash asks for it),
 * and lives for the whole process, so a recreated activity keeps the unlocked session.
 */
internal class AppLockController(
    preferences: AppPreferencesRepository,
    scope: CoroutineScope,
    private val now: () -> Long,
) : AppLock {

    private val _state = MutableStateFlow(AppLockState.Checking)
    override val state: StateFlow<AppLockState> = _state.asStateFlow()

    private val _settings = MutableStateFlow<AppLockSettings?>(null)

    /** The stored settings, `null` until read. */
    val settings: StateFlow<AppLockSettings?> = _settings.asStateFlow()

    private val firstRead = CompletableDeferred<Unit>()
    private val guard = Any()
    private var backgroundedAt: Long? = null

    init {
        scope.launch {
            preferences.preferences.map { it.appLock }.distinctUntilChanged().collect { onSettings(it) }
        }
    }

    override suspend fun awaitFirstRead() = firstRead.await()

    private fun onSettings(stored: AppLockSettings): Unit = synchronized(guard) {
        val first = _settings.value == null
        _settings.value = stored
        _state.value = when {
            !stored.enabled -> AppLockState.Unlocked
            first -> AppLockState.Locked
            else -> _state.value
        }
        firstRead.complete(Unit)
    }

    /** The app went to the background (no activity started). */
    fun onBackground() {
        synchronized(guard) {
            val lock = _settings.value ?: return
            if (!lock.enabled || _state.value != AppLockState.Unlocked) return
            backgroundedAt = now()
            if (lock.timeout == LockTimeout.Immediately) _state.value = AppLockState.Locked
        }
    }

    /** The app came back to the foreground. */
    fun onForeground() {
        synchronized(guard) {
            val since = backgroundedAt ?: return
            backgroundedAt = null
            val lock = _settings.value ?: return
            if (lock.enabled && _state.value == AppLockState.Unlocked && now() - since >= lock.timeout.millis) {
                _state.value = AppLockState.Locked
            }
        }
    }

    /** The user authenticated with `BiometricPrompt`. */
    fun unlock(): Unit = synchronized(guard) {
        if (_state.value == AppLockState.Locked) _state.value = AppLockState.Unlocked
    }
}

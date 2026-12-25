package com.manikant.valo.feature.lock.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.feature.lock.api.AppLockState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The lock gate's state (L-01): locked or not, the screen privacy settings, and the last error. */
internal class LockViewModel(
    private val controller: AppLockController,
    private val preferences: AppPreferencesRepository,
) : ViewModel() {

    val state: StateFlow<AppLockState> = controller.state

    /** `null` until read: the gate then blocks screenshots, the safe default. */
    val settings: StateFlow<AppLockSettings?> = controller.settings

    private val _message = MutableStateFlow<String?>(null)

    /** The system's words for the last failed attempt (such as a lockout), or `null`. */
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _opening = MutableStateFlow(false)

    /**
     * True from a successful unlock until the lock screen has shown Valo putting the padlock down
     * ([onOpened]): the gate keeps the lock screen over the app for that moment. Only a real
     * unlock sets it, so starting with app lock off never plays it.
     */
    val opening: StateFlow<Boolean> = _opening.asStateFlow()

    fun onForeground() = controller.onForeground()

    fun onBackground() {
        _opening.value = false
        controller.onBackground()
    }

    fun onOutcome(outcome: LockAuthOutcome) {
        _message.value = (outcome as? LockAuthOutcome.Failed)?.message
        if (outcome == LockAuthOutcome.Success) {
            _opening.value = true
            controller.unlock()
        }
    }

    /** The lock screen has finished opening. */
    fun onOpened() {
        _opening.value = false
    }

    /**
     * The phone lost its screen lock, so there is nothing to ask for. Removing a screen lock needs
     * that lock, so whoever holds the phone could open Valo anyway: turn app lock off and open,
     * rather than shut the user out of their own data.
     */
    fun openWithoutScreenLock() {
        _message.value = null
        viewModelScope.launch { preferences.setAppLockEnabled(false) }
    }
}

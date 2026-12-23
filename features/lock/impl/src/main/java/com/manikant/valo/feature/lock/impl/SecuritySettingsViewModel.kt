package com.manikant.valo.feature.lock.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.LockTimeout
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * T-04 Security's settings. Turning app lock on or off is only saved after the user passes the
 * same prompt the lock screen uses ([onLockConfirmed]), so app lock can't be switched on for a
 * phone that can't unlock it, nor off by someone who can't.
 */
internal class SecuritySettingsViewModel(
    controller: AppLockController,
    private val preferences: AppPreferencesRepository,
) : ViewModel() {

    /** `null` until read. */
    val settings: StateFlow<AppLockSettings?> = controller.settings

    fun onLockConfirmed(enabled: Boolean) {
        viewModelScope.launch { preferences.setAppLockEnabled(enabled) }
    }

    fun onTimeoutSelected(timeout: LockTimeout) {
        viewModelScope.launch { preferences.setLockTimeout(timeout) }
    }

    fun onBlockScreenshotsChanged(blocked: Boolean) {
        viewModelScope.launch { preferences.setBlockScreenshots(blocked) }
    }
}

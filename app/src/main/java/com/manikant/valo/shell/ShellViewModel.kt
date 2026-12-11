package com.manikant.valo.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.feature.alerts.api.UnreadAlerts
import com.manikant.valo.theme.DisplayPreferences
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the shell's top bar shows on every main section: privacy mode and the alerts badge. */
internal class ShellViewModel(
    displayPreferences: DisplayPreferences,
    private val preferences: AppPreferencesRepository,
    unreadAlerts: UnreadAlerts,
) : ViewModel() {

    /**
     * Privacy mode, as `MainActivity` already provides it to every `AmountText` through
     * `LocalPrivacyMode`: the same loaded value, so the eye and the amounts never disagree.
     */
    val privacyMode: StateFlow<Boolean> = displayPreferences.privacyMode

    /** Unread alerts for the bell's badge; 0 (no badge) until the first count arrives. */
    val unreadAlerts: StateFlow<Int> = unreadAlerts.count
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), initialValue = 0)

    /**
     * Saves privacy mode in DataStore. Every amount in the app follows on the next frame, through
     * `DisplayPreferences`, and the choice survives a restart.
     */
    fun setPrivacyMode(hidden: Boolean) {
        viewModelScope.launch { preferences.setPrivacyMode(hidden) }
    }

    private companion object {
        /** Survives a configuration change (a fold or unfold) without restarting the upstream flow. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

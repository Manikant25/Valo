package com.manikant.valo.shell

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.feature.alerts.api.UnreadAlerts
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** What the shell's top bar shows on every main section: the alerts badge. */
internal class ShellViewModel(unreadAlerts: UnreadAlerts) : ViewModel() {

    /** Unread alerts for the bell's badge; 0 (no badge) until the first count arrives. */
    val unreadAlerts: StateFlow<Int> = unreadAlerts.count
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), initialValue = 0)

    private companion object {
        /** Survives a configuration change (a fold or unfold) without restarting the upstream flow. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

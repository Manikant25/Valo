package com.manikant.valo.feature.alerts.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.store.AlertSettings
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The alert notification settings; `null` until read. */
internal class AlertSettingsViewModel(private val store: AlertsStore) : ViewModel() {

    val settings: StateFlow<AlertSettings?> = store.state.map { it.settings }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    fun set(kind: AlertKind, on: Boolean) {
        viewModelScope.launch { store.update { it.copy(settings = it.settings.with(kind, on)) } }
    }

    /** Quiet hours on or off, and their window in minutes after midnight. */
    fun setQuietHours(on: Boolean, from: Int, until: Int) {
        viewModelScope.launch {
            store.update { it.copy(settings = it.settings.copy(quietHours = on, quietFrom = from, quietUntil = until)) }
        }
    }

    fun setMonthlyReview(on: Boolean) {
        viewModelScope.launch { store.update { it.copy(settings = it.settings.copy(monthlyReview = on)) } }
    }

    /** The notification while Valo reads in the background (#292). */
    fun setBackgroundReading(on: Boolean) {
        viewModelScope.launch { store.update { it.copy(settings = it.settings.copy(backgroundReading = on)) } }
    }

    /** "Valo has your answer" (#292). */
    fun setAnswersReady(on: Boolean) {
        viewModelScope.launch { store.update { it.copy(settings = it.settings.copy(answersReady = on)) } }
    }

    fun setAmountsOnLockScreen(on: Boolean) {
        viewModelScope.launch { store.update { it.copy(settings = it.settings.copy(amountsOnLockScreen = on)) } }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

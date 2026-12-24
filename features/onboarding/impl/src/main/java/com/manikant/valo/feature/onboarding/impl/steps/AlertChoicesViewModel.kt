package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.feature.alerts.api.AlertPreferences
import com.manikant.valo.feature.alerts.api.AlertType
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingStateStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * O-13's switches, one per kind of alert, in the same store as Alerts settings. The first time the
 * step shows, scam warnings are switched on (recommended); the user's changes stand after that.
 * [enabled] is `null` until read.
 */
internal class AlertChoicesViewModel(private val alerts: AlertPreferences, private val store: OnboardingStateStore) :
    ViewModel() {

    val enabled: StateFlow<Set<AlertType>?> =
        alerts.enabled.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            if (store.extras.first().alertDefaultsApplied) return@launch
            RECOMMENDED.forEach { alerts.setEnabled(it, on = true) }
            store.update { it.copy(alertDefaultsApplied = true) }
        }
    }

    fun set(type: AlertType, on: Boolean) {
        viewModelScope.launch { alerts.setEnabled(type, on) }
    }

    companion object {
        /** Switched on for the user the first time, and marked "Recommended". */
        val RECOMMENDED: Set<AlertType> = setOf(AlertType.SCAMS)

        /** The order of the switches on O-13. */
        val ORDER: List<AlertType> = listOf(AlertType.DUES, AlertType.PACE, AlertType.REFUNDS, AlertType.SCAMS)
    }
}

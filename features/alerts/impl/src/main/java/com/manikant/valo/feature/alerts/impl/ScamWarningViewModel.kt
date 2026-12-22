package com.manikant.valo.feature.alerts.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.data.assistant.SafetySource
import com.manikant.valo.feature.alerts.impl.engine.ScamAlert
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** N-02 for one scam alert. */
internal sealed interface ScamWarningUiState {
    data object Loading : ScamWarningUiState

    /** The alert is gone: dismissed long ago and trimmed, or never was. */
    data object Gone : ScamWarningUiState

    /** [help] names the active region's helpline and reporting site, when it has them. */
    data class Shown(val alert: ScamAlert, val help: ScamText) : ScamWarningUiState
}

internal class ScamWarningViewModel(
    private val alertId: String,
    private val inbox: AlertsInbox,
    safety: SafetySource,
) : ViewModel() {

    val state: StateFlow<ScamWarningUiState> =
        combine(inbox.everything, flow { emit(safety.current().help) }) { alerts, help ->
            if (alerts == null) {
                ScamWarningUiState.Loading
            } else {
                (alerts.firstOrNull { it.id == alertId } as? ScamAlert)?.let { ScamWarningUiState.Shown(it, help) }
                    ?: ScamWarningUiState.Gone
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ScamWarningUiState.Loading)

    init {
        viewModelScope.launch { inbox.markRead(alertId) }
    }

    /** "Mark as safe": the alert leaves the inbox. */
    fun markSafe() {
        viewModelScope.launch { inbox.dismiss(alertId) }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

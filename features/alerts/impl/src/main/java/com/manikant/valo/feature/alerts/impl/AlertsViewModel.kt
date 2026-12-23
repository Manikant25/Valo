package com.manikant.valo.feature.alerts.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** N-01: the inbox, filtered by kind ([filter], `null` for all). */
internal data class AlertsUiState(
    /** `null` while the ledger is being restored. */
    val alerts: List<InboxAlert>? = null,
    val filter: AlertKind? = null,
    /** Whether any alert notification is turned on; the screen points to the settings when none is. */
    val anyNotifications: Boolean = true,
) {
    val shown: List<InboxAlert>? get() = alerts?.filter { filter == null || it.alert.kind == filter }
    val hasUnread: Boolean get() = alerts?.any { !it.read } == true
}

internal class AlertsViewModel(private val inbox: AlertsInbox, store: AlertsStore) : ViewModel() {

    private val filter = MutableStateFlow<AlertKind?>(null)

    val state: StateFlow<AlertsUiState> = combine(inbox.alerts, filter, store.state) { alerts, kind, stored ->
        val settings = stored.settings
        AlertsUiState(alerts, kind, AlertKind.entries.any(settings::notifies))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AlertsUiState())

    fun filter(kind: AlertKind?) {
        filter.value = kind
    }

    fun open(id: String) {
        viewModelScope.launch { inbox.markRead(id) }
    }

    fun dismiss(id: String) {
        viewModelScope.launch { inbox.dismiss(id) }
    }

    fun markAllRead() {
        val ids = state.value.alerts.orEmpty().filter { !it.read }.map { it.alert.id }
        viewModelScope.launch { inbox.markAllRead(ids) }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

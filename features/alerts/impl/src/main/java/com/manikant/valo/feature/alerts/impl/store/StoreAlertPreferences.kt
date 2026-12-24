package com.manikant.valo.feature.alerts.impl.store

import com.manikant.valo.feature.alerts.api.AlertPreferences
import com.manikant.valo.feature.alerts.api.AlertType
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [AlertPreferences] over the alerts store's [AlertSettings], so Alerts settings shows the same switches. */
internal class StoreAlertPreferences(private val store: AlertsStore) : AlertPreferences {

    override val enabled: Flow<Set<AlertType>> = store.state
        .map { state -> AlertType.entries.filterTo(mutableSetOf()) { state.settings.notifies(it.kind) } }
        .distinctUntilChanged()

    override suspend fun setEnabled(type: AlertType, on: Boolean) {
        store.update { it.copy(settings = it.settings.with(type.kind, on)) }
    }
}

internal val AlertType.kind: AlertKind
    get() = when (this) {
        AlertType.DUES -> AlertKind.DUE
        AlertType.PACE -> AlertKind.PACE
        AlertType.REFUNDS -> AlertKind.REFUND
        AlertType.SCAMS -> AlertKind.SCAM
    }

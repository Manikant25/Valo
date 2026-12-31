package com.manikant.valo.feature.alerts.impl.store

import com.manikant.valo.core.data.notify.NoticeSwitches
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [NoticeSwitches] from the alert settings the user sets in Alerts' settings (#292). */
class StoreNoticeSwitches(store: AlertsStore) : NoticeSwitches {
    override val backgroundReading: Flow<Boolean> =
        store.state.map { it.settings.backgroundReading }.distinctUntilChanged()

    override val answersReady: Flow<Boolean> = store.state.map { it.settings.answersReady }.distinctUntilChanged()
}

package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.feature.alerts.api.UnreadAlerts
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.koin.core.module.Module
import org.koin.dsl.module

/** Alerts' Koin module, added to the graph by `:app`. */
val alertsModule: Module = module {
    single<UnreadAlerts> { EmptyAlertsInbox }
}

/**
 * Nothing records alerts yet, so nothing is ever unread and the bell shows no badge. Replaced by
 * the stored inbox when the alerts engine and N-01 arrive.
 */
internal object EmptyAlertsInbox : UnreadAlerts {
    override val count: Flow<Int> = flowOf(0)
}

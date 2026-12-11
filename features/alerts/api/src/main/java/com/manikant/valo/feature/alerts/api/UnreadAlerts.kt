package com.manikant.valo.feature.alerts.api

import kotlinx.coroutines.flow.Flow

/**
 * How many alerts the user hasn't opened yet: the badge on the top bar's bell (APP_SPEC §7).
 * Bound by `:features:alerts:impl`; the app shell reads it through this interface only.
 */
interface UnreadAlerts {
    /** The current count, then every change. Never negative. */
    val count: Flow<Int>
}

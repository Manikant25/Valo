package com.manikant.valo.feature.alerts.api

import kotlinx.serialization.Serializable

/**
 * N-01 Alerts inbox (APP_SPEC §8.6): every nudge Valo has sent, opened from the bell in the top
 * bar. Type-safe Navigation Compose route.
 */
@Serializable
data object AlertsRoute

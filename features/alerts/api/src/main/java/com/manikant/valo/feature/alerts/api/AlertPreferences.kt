package com.manikant.valo.feature.alerts.api

import kotlinx.coroutines.flow.Flow

/** The kinds of alert that may post a notification, each with its own switch (APP_SPEC §8.6, §9). */
enum class AlertType {
    /** A bill or recurring payment is due soon. */
    DUES,

    /** A category is spending faster than usual. */
    PACE,

    /** A failed payment's refund hasn't been seen yet. */
    REFUNDS,

    /** A message looks like a scam. */
    SCAMS,
}

/**
 * Which kinds of alert may notify: the same switches as Alerts settings, kept in the alerts store.
 * Bound by `:features:alerts:impl`; onboarding's notifications step (O-13) sets them before it asks
 * for `POST_NOTIFICATIONS`.
 */
interface AlertPreferences {
    /** The kinds switched on, then every change. */
    val enabled: Flow<Set<AlertType>>

    suspend fun setEnabled(type: AlertType, on: Boolean)
}

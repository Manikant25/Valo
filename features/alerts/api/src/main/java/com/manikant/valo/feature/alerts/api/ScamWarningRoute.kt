package com.manikant.valo.feature.alerts.api

import kotlinx.serialization.Serializable

/**
 * N-02 Scam warning (APP_SPEC §8.6): the full-screen warning for one scam alert, opened from its
 * notification or from the Alerts inbox. [alertId] is the alert's id in the inbox.
 */
@Serializable
data class ScamWarningRoute(val alertId: String)

/** The alert notification settings (APP_SPEC §9): which alerts may notify, and lock-screen privacy. */
@Serializable
data object AlertSettingsRoute

/**
 * How an alert's notification opens the app: the launcher intent with the alert's id in
 * [EXTRA_ALERT_ID]. The app shell reads it and opens the alert (a scam warning, or the inbox).
 */
object AlertLaunch {
    const val EXTRA_ALERT_ID = "com.manikant.valo.extra.ALERT_ID"

    /** Scam alert ids start with this; they open [ScamWarningRoute], everything else the inbox. */
    const val SCAM_PREFIX = "scam:"

    /** The monthly review's notification (`review:2026-11`): it opens the review screen (H-04). */
    const val REVIEW_PREFIX = "review:"
}

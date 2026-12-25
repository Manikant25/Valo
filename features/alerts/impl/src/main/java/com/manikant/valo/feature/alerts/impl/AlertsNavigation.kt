package com.manikant.valo.feature.alerts.impl

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.manikant.valo.feature.alerts.api.AlertLaunch
import com.manikant.valo.feature.alerts.api.AlertSettingsRoute
import com.manikant.valo.feature.alerts.api.AlertsRoute
import com.manikant.valo.feature.alerts.api.ScamWarningRoute
import com.manikant.valo.feature.home.api.HomeMonthlyReviewRoute

/**
 * Adds Alerts to the app's NavHost, each a full screen with its own top bar and a back arrow: the
 * inbox (N-01), a scam warning (N-02) and the alert settings.
 */
fun NavGraphBuilder.alertsScreen(navController: NavController, onBack: () -> Unit) {
    composable<AlertsRoute> {
        AlertsRoute(
            onBack = onBack,
            onOpenScam = { navController.navigate(ScamWarningRoute(it)) },
            onOpenSettings = { navController.navigate(AlertSettingsRoute) },
        )
    }
    composable<ScamWarningRoute> { entry ->
        ScamWarningRoute(alertId = entry.toRoute<ScamWarningRoute>().alertId, onBack = onBack)
    }
    composable<AlertSettingsRoute> { AlertSettingsRoute(onBack = onBack) }
}

/** Opens the alert a notification was for: a scam's warning, the monthly review, anything else in the inbox. */
fun NavController.openAlert(alertId: String) {
    when {
        alertId.startsWith(AlertLaunch.SCAM_PREFIX) -> navigate(ScamWarningRoute(alertId))
        alertId.startsWith(AlertLaunch.REVIEW_PREFIX) -> navigate(HomeMonthlyReviewRoute) { launchSingleTop = true }
        else -> navigate(AlertsRoute)
    }
}

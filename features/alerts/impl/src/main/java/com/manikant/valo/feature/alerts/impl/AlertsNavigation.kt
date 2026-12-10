package com.manikant.valo.feature.alerts.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.alerts.api.AlertsRoute

/** Adds Alerts to the app's NavHost: a full screen with its own top bar and a back arrow. */
fun NavGraphBuilder.alertsScreen(onBack: () -> Unit) {
    composable<AlertsRoute> { AlertsScreen(onBack = onBack) }
}

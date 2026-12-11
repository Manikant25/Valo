package com.manikant.valo.feature.settings.impl

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.settings.api.SettingsRoute

/**
 * Adds Settings to the app's NavHost: a full screen with its own top bar and a back arrow.
 * `:app` passes [developerEntry] (the card that opens T-11 Developer) in debug builds only.
 */
fun NavGraphBuilder.settingsScreen(onBack: () -> Unit, developerEntry: (@Composable () -> Unit)? = null) {
    composable<SettingsRoute> { SettingsScreen(onBack = onBack, developerEntry = developerEntry) }
}

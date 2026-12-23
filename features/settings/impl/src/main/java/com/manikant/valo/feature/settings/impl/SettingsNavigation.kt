package com.manikant.valo.feature.settings.impl

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.settings.api.BrainRoute
import com.manikant.valo.feature.settings.api.SettingsRoute
import com.manikant.valo.feature.settings.impl.brain.BrainRouteScreen

/**
 * Adds Settings to the app's NavHost: a full screen with its own top bar and a back arrow, and
 * T-05 Valo's brain ([BrainRoute]) under it, opened with [onOpenBrain]. `:app` passes
 * [securitySection] (T-04, from the lock feature) and, in debug builds only, [developerEntry]
 * (the card that opens T-11 Developer).
 */
fun NavGraphBuilder.settingsScreen(
    onBack: () -> Unit,
    onOpenBrain: (() -> Unit)? = null,
    securitySection: (@Composable () -> Unit)? = null,
    developerEntry: (@Composable () -> Unit)? = null,
) {
    composable<SettingsRoute> {
        SettingsScreen(
            onBack = onBack,
            onOpenBrain = onOpenBrain,
            securitySection = securitySection,
            developerEntry = developerEntry,
        )
    }
    composable<BrainRoute> { BrainRouteScreen(onBack = onBack) }
}

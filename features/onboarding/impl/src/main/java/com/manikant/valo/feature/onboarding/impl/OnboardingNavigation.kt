package com.manikant.valo.feature.onboarding.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.onboarding.api.OnboardingRoute

/** Adds Onboarding to the app's NavHost: a full screen with its own top bar and a back arrow. */
fun NavGraphBuilder.onboardingScreen(onBack: () -> Unit) {
    composable<OnboardingRoute> { OnboardingScreen(onBack = onBack) }
}

package com.manikant.valo.feature.onboarding.impl

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.onboarding.api.OnboardingRoute
import com.manikant.valo.feature.onboarding.impl.ui.OnboardingHooks
import com.manikant.valo.feature.onboarding.impl.ui.OnboardingScreen

/**
 * Adds Onboarding to the app's NavHost: a full screen with its own progress bar (the shell shows no
 * top bar or navigation over it). `:app` starts there until setup is done ([hooks] say what the
 * screen may open), then replaces it with Home.
 */
fun NavGraphBuilder.onboardingScreen(hooks: OnboardingHooks) {
    composable<OnboardingRoute> { OnboardingScreen(hooks = hooks) }
}

/**
 * Leaves onboarding for [home] for good: onboarding is popped, so Back from Home leaves the app, and
 * [home] becomes the graph's start, so the sections' saved back stacks work as after a restart.
 */
fun NavController.finishOnboarding(home: Any) {
    graph.setStartDestination(home)
    navigate(home) {
        popUpTo<OnboardingRoute> { inclusive = true }
        launchSingleTop = true
    }
}

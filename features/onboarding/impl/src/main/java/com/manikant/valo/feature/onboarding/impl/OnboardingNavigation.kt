package com.manikant.valo.feature.onboarding.impl

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.onboarding.api.DataSourcesRoute
import com.manikant.valo.feature.onboarding.api.OnboardingRoute
import com.manikant.valo.feature.onboarding.impl.sources.DataSourcesRouteScreen
import com.manikant.valo.feature.onboarding.impl.sources.NotificationAppsRouteScreen
import com.manikant.valo.feature.onboarding.impl.ui.OnboardingHooks
import com.manikant.valo.feature.onboarding.impl.ui.OnboardingScreen
import kotlinx.serialization.Serializable

/**
 * Adds Onboarding to the app's NavHost: a full screen with its own progress bar (the shell shows no
 * top bar or navigation over it). `:app` starts there until setup is done ([hooks] say what the
 * screen may open), then replaces it with Home.
 */
fun NavGraphBuilder.onboardingScreen(hooks: OnboardingHooks) {
    composable<OnboardingRoute> {
        // The shell leaves full screens edge to edge (#211): keep clear of the system bars here.
        Box(Modifier.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))) {
            OnboardingScreen(hooks = hooks)
        }
    }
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

/**
 * Adds C-04 Data sources ([DataSourcesRoute]) and its notification app list to the app's NavHost,
 * both full screens with a back arrow.
 */
fun NavGraphBuilder.dataSourcesScreen(navController: NavController, onBack: () -> Unit) {
    composable<DataSourcesRoute> {
        DataSourcesRouteScreen(
            onBack = onBack,
            onChooseApps = { navController.navigate(NotificationAppsRoute) { launchSingleTop = true } },
        )
    }
    composable<NotificationAppsRoute> { NotificationAppsRouteScreen(onBack = onBack) }
}

/** C-04's notification app list; only Data sources opens it. */
@Serializable
internal data object NotificationAppsRoute

package com.manikant.valo.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.manikant.valo.debug.DeveloperScreens
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.feature.home.impl.homeScreen

/**
 * The app's single NavHost. Each feature contributes its destinations through a
 * `NavGraphBuilder` extension from its `:impl` module; routes come from its `:api` module.
 * Debug builds add the developer screens and their entry on Home ([DeveloperScreens]).
 */
@Composable
fun ValoNavHost(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = HomeRoute,
        modifier = modifier,
    ) {
        homeScreen(developerEntry = DeveloperScreens.entry?.invoke(navController))
        DeveloperScreens.destinations(this, navController)
    }
}

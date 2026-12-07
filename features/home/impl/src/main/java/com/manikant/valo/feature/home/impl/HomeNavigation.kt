package com.manikant.valo.feature.home.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.home.api.HomeRoute

/** Adds the Home destination to the app's NavHost. Called from `:app`. */
fun NavGraphBuilder.homeScreen() {
    composable<HomeRoute> {
        HomeScreen()
    }
}

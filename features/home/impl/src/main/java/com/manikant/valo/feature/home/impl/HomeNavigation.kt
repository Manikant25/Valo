package com.manikant.valo.feature.home.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.home.api.HomeRoute
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds the Home destination to the app's NavHost. Called from `:app`, which passes
 * [developerEntry] (the card that opens the developer screens) in debug builds only.
 */
fun NavGraphBuilder.homeScreen(developerEntry: (@Composable () -> Unit)? = null) {
    composable<HomeRoute> {
        val viewModel: HomeViewModel = koinViewModel()
        val theme by viewModel.theme.collectAsStateWithLifecycle()
        HomeScreen(theme = theme, onThemeSelected = viewModel::onThemeSelected, developerEntry = developerEntry)
    }
}

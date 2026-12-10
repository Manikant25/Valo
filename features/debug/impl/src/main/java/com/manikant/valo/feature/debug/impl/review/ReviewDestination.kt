package com.manikant.valo.feature.debug.impl.review

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.debug.impl.DebugRoutes
import org.koin.compose.viewmodel.koinViewModel

internal fun NavGraphBuilder.reviewDestination(navController: NavController) {
    composable<DebugRoutes.Review> {
        val viewModel: ReviewViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        ReviewScreen(
            state,
            viewModel,
            onMessage = { navController.navigate(DebugRoutes.Message(it)) },
            onBack = navController::popBackStack,
        )
    }
}

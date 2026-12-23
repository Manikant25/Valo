package com.manikant.valo.feature.debug.impl.spotcheck

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.debug.impl.DebugRoutes
import org.koin.compose.viewmodel.koinViewModel

internal fun NavGraphBuilder.spotCheckDestination(onBack: () -> Unit) {
    composable<DebugRoutes.SpotCheck> {
        val viewModel: SpotCheckViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        SpotCheckScreen(state, onRun = viewModel::run, onCancel = viewModel::cancel, onBack = onBack)
    }
}

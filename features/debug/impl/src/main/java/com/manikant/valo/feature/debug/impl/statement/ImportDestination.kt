package com.manikant.valo.feature.debug.impl.statement

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.debug.impl.DebugRoutes
import org.koin.compose.viewmodel.koinViewModel

internal fun NavGraphBuilder.importDestination(onBack: () -> Unit) {
    composable<DebugRoutes.Import> {
        val viewModel: ImportViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        ImportScreen(state, viewModel, onBack)
    }
}

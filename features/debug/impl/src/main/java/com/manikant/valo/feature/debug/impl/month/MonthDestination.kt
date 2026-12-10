package com.manikant.valo.feature.debug.impl.month

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.debug.impl.DebugRoutes
import org.koin.compose.viewmodel.koinViewModel

internal fun NavGraphBuilder.monthDestination(onBack: () -> Unit) {
    composable<DebugRoutes.Month> {
        val viewModel: MonthViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        MonthScreen(state, onPrevious = viewModel::previous, onNext = viewModel::next, onBack = onBack)
    }
}

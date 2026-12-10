package com.manikant.valo.feature.debug.impl.sources

import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.debug.impl.DebugRoutes
import org.koin.compose.viewmodel.koinViewModel

internal fun NavGraphBuilder.sourcesDestination(onBack: () -> Unit) {
    composable<DebugRoutes.Sources> {
        val viewModel: SourcesViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        // Access may have changed in system settings or a permission dialog.
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshSources() }
        SourcesScreen(state, viewModel, onBack)
    }
}

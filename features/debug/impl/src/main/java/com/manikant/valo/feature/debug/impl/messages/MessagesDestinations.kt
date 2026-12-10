package com.manikant.valo.feature.debug.impl.messages

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.manikant.valo.feature.debug.impl.DebugRoutes
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

internal fun NavGraphBuilder.messagesDestinations(navController: NavController) {
    val openMessage: (String) -> Unit = { navController.navigate(DebugRoutes.Message(it)) }
    composable<DebugRoutes.Messages> {
        val viewModel: MessagesViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        MessagesScreen(state, viewModel, onMessage = openMessage, onBack = navController::popBackStack)
    }
    composable<DebugRoutes.Message> { entry ->
        val route = entry.toRoute<DebugRoutes.Message>()
        val viewModel: MessageDetailViewModel = koinViewModel(key = route.id) { parametersOf(route.id) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        MessageDetailScreen(state, onMessage = openMessage, onBack = navController::popBackStack)
    }
}

package com.manikant.valo.feature.debug.impl.accounts

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.manikant.valo.feature.accounts.api.AccountsConfirmRoute
import com.manikant.valo.feature.debug.impl.DebugRoutes
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

internal fun NavGraphBuilder.accountsDestinations(navController: NavController) {
    composable<DebugRoutes.Accounts> {
        val viewModel: AccountsViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        AccountsScreen(
            state,
            onAccount = { navController.navigate(DebugRoutes.Account(it)) },
            onConfirmAndLabel = { navController.navigate(AccountsConfirmRoute) },
            onBack = navController::popBackStack,
        )
    }
    composable<DebugRoutes.Account> { entry ->
        val route = entry.toRoute<DebugRoutes.Account>()
        val viewModel: AccountLedgerViewModel = koinViewModel(key = route.id) { parametersOf(route.id) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        AccountLedgerScreen(state, onBack = navController::popBackStack)
    }
}

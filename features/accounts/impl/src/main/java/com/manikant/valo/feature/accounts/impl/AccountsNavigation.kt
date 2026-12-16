package com.manikant.valo.feature.accounts.impl

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.feature.accounts.api.AccountsConfirmRoute
import com.manikant.valo.feature.accounts.api.AccountsRoute
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds Accounts to the app's NavHost. [AccountsRoute] is one of the main sections: `:app` draws
 * the top bar and the bottom bar or rail around it, and switches to it with the section's saved
 * state. [AccountsConfirmRoute] shows the same list as a full screen with a back arrow
 * ([onBack]), for the developer screens and, later, onboarding (O-09).
 */
fun NavGraphBuilder.accountsSection(onBack: () -> Unit) {
    composable<AccountsRoute> { AccountsRouteContent() }
    composable<AccountsConfirmRoute> {
        ValoScaffold(title = stringResource(R.string.accounts_confirm_title), onBack = onBack) { padding ->
            AccountsRouteContent(Modifier.padding(padding))
        }
    }
}

/** Opens "Confirm your accounts" as a full screen. */
fun NavController.navigateToAccountsConfirm() = navigate(AccountsConfirmRoute) { launchSingleTop = true }

@Composable
private fun AccountsRouteContent(modifier: Modifier = Modifier) {
    val viewModel: AccountsViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    AccountsScreen(
        state = state,
        actions = AccountsActions(
            onConfirm = viewModel::confirm,
            onMerge = viewModel::merge,
            onNotMine = viewModel::notMine,
            onRestore = viewModel::restore,
        ),
        modifier = modifier,
    )
}

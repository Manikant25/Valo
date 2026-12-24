package com.manikant.valo.feature.debug.impl

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.activity.api.QuickAddRoute
import com.manikant.valo.feature.debug.api.DebugRoute
import com.manikant.valo.feature.debug.impl.accounts.accountsDestinations
import com.manikant.valo.feature.debug.impl.hub.HubActions
import com.manikant.valo.feature.debug.impl.hub.HubScreen
import com.manikant.valo.feature.debug.impl.hub.HubViewModel
import com.manikant.valo.feature.debug.impl.messages.messagesDestinations
import com.manikant.valo.feature.debug.impl.month.monthDestination
import com.manikant.valo.feature.debug.impl.playground.playgroundDestination
import com.manikant.valo.feature.debug.impl.review.reviewDestination
import com.manikant.valo.feature.debug.impl.sources.sourcesDestination
import com.manikant.valo.feature.debug.impl.spotcheck.spotCheckDestination
import com.manikant.valo.feature.debug.impl.statement.importDestination
import com.manikant.valo.feature.debug.impl.ui.Note
import org.koin.compose.viewmodel.koinViewModel

fun NavController.navigateToDebug() = navigate(DebugRoute)

/** The developer screens, under [DebugRoute]. Called from `:app`'s debug source set only. */
fun NavGraphBuilder.debugScreens(navController: NavController) {
    navigation<DebugRoute>(startDestination = DebugRoutes.Hub) {
        composable<DebugRoutes.Hub> {
            val viewModel: HubViewModel = koinViewModel()
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            HubScreen(
                state = state,
                actions = HubActions(
                    onBack = { navController.popBackStack() },
                    onSources = { navController.navigate(DebugRoutes.Sources) },
                    onMessages = { navController.navigate(DebugRoutes.Messages) },
                    onReview = { navController.navigate(DebugRoutes.Review) },
                    onAccounts = { navController.navigate(DebugRoutes.Accounts) },
                    onMonth = { navController.navigate(DebugRoutes.Month) },
                    onImport = { navController.navigate(DebugRoutes.Import) },
                    onPlayground = { navController.navigate(DebugRoutes.Playground) },
                    onSpotCheck = { navController.navigate(DebugRoutes.SpotCheck) },
                    onQuickAdd = { navController.navigate(QuickAddRoute) },
                    onRunModel = viewModel::runModel,
                    onCancelModel = viewModel::cancelModel,
                    onRetryModel = viewModel::retryModel,
                ),
            )
        }
        sourcesDestination(onBack = navController::popBackStack)
        importDestination(onBack = navController::popBackStack)
        reviewDestination(navController)
        monthDestination(onBack = navController::popBackStack)
        accountsDestinations(navController)
        messagesDestinations(navController)
        playgroundDestination(onBack = navController::popBackStack)
        spotCheckDestination(onBack = navController::popBackStack)
    }
}

/**
 * The "Developer" card on Home. Home receives it from `:app`'s debug source set, so release
 * builds have neither the card nor its text.
 */
@Composable
fun DeveloperEntry(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth(), onClick = onClick) {
        Text(stringResource(R.string.debug_entry_title), style = ValoTheme.typography.titleMd)
        Note(stringResource(R.string.debug_entry_body), Modifier.padding(top = ValoTheme.spacing.xs))
    }
}

@ValoPreviews
@Composable
private fun DeveloperEntryPreview() {
    ValoPreviewTheme { DeveloperEntry(onClick = {}) }
}

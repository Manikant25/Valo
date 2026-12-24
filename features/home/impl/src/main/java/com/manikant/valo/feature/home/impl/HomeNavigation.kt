package com.manikant.valo.feature.home.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.home.api.HomeCoverageRoute
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.feature.home.impl.coverage.CoverageScreen
import com.manikant.valo.feature.home.impl.coverage.CoverageViewModel
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds Home (H-01) and its coverage screen (H-03, a full screen with a back arrow) to the app's
 * NavHost. Called from `:app`, which passes [developerEntry] (the card that opens the developer
 * screens) in debug builds only.
 */
fun NavGraphBuilder.homeScreen(
    onOpenCoverage: () -> Unit,
    onBack: () -> Unit,
    developerEntry: (@Composable () -> Unit)? = null,
) {
    composable<HomeRoute> {
        val viewModel: HomeViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        val theme by viewModel.theme.collectAsStateWithLifecycle()
        HomeScreen(
            state = state,
            theme = theme,
            onThemeSelected = viewModel::onThemeSelected,
            onOpenCoverage = onOpenCoverage,
            onReportNumber = viewModel::onReportNumber,
            developerEntry = developerEntry,
        )
    }
    composable<HomeCoverageRoute> {
        val viewModel: CoverageViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        CoverageScreen(state = state, onBack = onBack)
    }
}

/** Opens H-03 from Home's coverage meter. */
fun NavController.navigateToHomeCoverage() = navigate(HomeCoverageRoute) { launchSingleTop = true }

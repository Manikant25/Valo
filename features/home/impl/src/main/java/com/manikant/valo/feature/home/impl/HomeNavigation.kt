package com.manikant.valo.feature.home.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.home.api.HomeCoverageRoute
import com.manikant.valo.feature.home.api.HomeMonthlyReviewRoute
import com.manikant.valo.feature.home.api.HomeRoute
import com.manikant.valo.feature.home.api.HomeTrendsRoute
import com.manikant.valo.feature.home.impl.coverage.CoverageScreen
import com.manikant.valo.feature.home.impl.coverage.CoverageViewModel
import com.manikant.valo.feature.home.impl.review.MonthlyReviewScreen
import com.manikant.valo.feature.home.impl.review.MonthlyReviewViewModel
import com.manikant.valo.feature.home.impl.trends.TrendsScreen
import com.manikant.valo.feature.home.impl.trends.TrendsViewModel
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds Home (H-01), its coverage screen (H-03), the monthly review (H-04) and the Trends page
 * (all full screens with a back arrow) to the app's NavHost. Called from `:app`, which passes [developerEntry] (the
 * card that opens the developer screens) in debug builds only. [onOpenSettings] opens Settings,
 * where daily exchange rates are turned on, from Home's no-rate banner.
 */
fun NavGraphBuilder.homeScreen(
    onOpenCoverage: () -> Unit,
    onOpenMonthlyReview: () -> Unit,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit = {},
    developerEntry: (@Composable () -> Unit)? = null,
    onOpenTrends: (() -> Unit)? = null,
) {
    composable<HomeRoute> {
        val viewModel: HomeViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        HomeScreen(
            state = state,
            onOpenCoverage = onOpenCoverage,
            onOpenMonthlyReview = onOpenMonthlyReview,
            onReportNumber = viewModel::onReportNumber,
            onAnswerOwnName = viewModel::onAnswerOwnName,
            onOpenSettings = onOpenSettings,
            developerEntry = developerEntry,
            onOpenTrends = onOpenTrends,
        )
    }
    composable<HomeCoverageRoute> {
        val viewModel: CoverageViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        CoverageScreen(state = state, onBack = onBack)
    }
    composable<HomeMonthlyReviewRoute> {
        val viewModel: MonthlyReviewViewModel = koinViewModel()
        val numbering = LocalNumberingStyle.current
        LaunchedEffect(viewModel, numbering) { viewModel.setNumbering(numbering) }
        val state by viewModel.state.collectAsStateWithLifecycle()
        MonthlyReviewScreen(state = state, onBack = onBack)
    }
    composable<HomeTrendsRoute> {
        val viewModel: TrendsViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        TrendsScreen(state = state, onBack = onBack)
    }
}

/** Opens H-03 from Home's coverage meter. */
fun NavController.navigateToHomeCoverage() = navigate(HomeCoverageRoute) { launchSingleTop = true }

/** Opens H-04 from Home's month header or the review's notification. */
fun NavController.navigateToMonthlyReview() = navigate(HomeMonthlyReviewRoute) { launchSingleTop = true }

/** Opens the Trends page from Home's Trends card. */
fun NavController.navigateToTrends() = navigate(HomeTrendsRoute) { launchSingleTop = true }

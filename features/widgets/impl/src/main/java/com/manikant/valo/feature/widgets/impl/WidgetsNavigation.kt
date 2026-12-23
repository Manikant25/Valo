package com.manikant.valo.feature.widgets.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.widgets.api.WidgetsRoute
import org.koin.compose.viewmodel.koinViewModel

/** Adds the widget's options to the app's NavHost: a full screen with its own top bar and a back arrow. */
fun NavGraphBuilder.widgetsScreen(onBack: () -> Unit) {
    composable<WidgetsRoute> { WidgetOptions(onBack = onBack) }
}

/** The options screen with its ViewModel; also shown by [WidgetSettingsActivity] from the home screen. */
@Composable
internal fun WidgetOptions(onBack: () -> Unit) {
    val viewModel: WidgetsViewModel = koinViewModel()
    val hideAmounts by viewModel.hideAmounts.collectAsStateWithLifecycle()
    WidgetsScreen(hideAmounts = hideAmounts, onHideAmountsSelected = viewModel::onHideAmountsSelected, onBack = onBack)
}

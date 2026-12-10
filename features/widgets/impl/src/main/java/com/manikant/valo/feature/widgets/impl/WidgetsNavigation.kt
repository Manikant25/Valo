package com.manikant.valo.feature.widgets.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.widgets.api.WidgetsRoute

/** Adds Widgets to the app's NavHost: a full screen with its own top bar and a back arrow. */
fun NavGraphBuilder.widgetsScreen(onBack: () -> Unit) {
    composable<WidgetsRoute> { WidgetsScreen(onBack = onBack) }
}

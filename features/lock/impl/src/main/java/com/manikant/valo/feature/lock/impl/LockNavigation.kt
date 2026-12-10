package com.manikant.valo.feature.lock.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.lock.api.LockRoute

/** Adds Lock to the app's NavHost: a full screen with its own top bar and a back arrow. */
fun NavGraphBuilder.lockScreen(onBack: () -> Unit) {
    composable<LockRoute> { LockScreen(onBack = onBack) }
}

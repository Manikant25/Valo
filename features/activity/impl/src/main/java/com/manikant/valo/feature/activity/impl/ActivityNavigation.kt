package com.manikant.valo.feature.activity.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.activity.api.ActivityRoute
import com.manikant.valo.feature.activity.api.QuickAddRoute
import com.manikant.valo.feature.activity.impl.quickadd.QuickAddDestination

/**
 * Adds Activity to the app's NavHost. It is one of the main sections: `:app` draws the top bar and
 * the bottom bar or rail around it, and switches to it with the section's saved state.
 */
fun NavGraphBuilder.activitySection() {
    composable<ActivityRoute> { ActivityScreen() }
}

/**
 * Adds quick add (text and voice). Only the developer screens open it until A-04 can save an entry
 * to the ledger; then Activity's + and the *Add cash expense* shortcut (W-02) will.
 */
fun NavGraphBuilder.quickAddScreen(onBack: () -> Unit) {
    composable<QuickAddRoute> { QuickAddDestination(onBack = onBack) }
}

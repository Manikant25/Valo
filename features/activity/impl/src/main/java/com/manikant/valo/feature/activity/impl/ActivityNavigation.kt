package com.manikant.valo.feature.activity.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.activity.api.ActivityRoute

/**
 * Adds Activity to the app's NavHost. It is one of the main sections: `:app` draws the top bar and
 * the bottom bar or rail around it, and switches to it with the section's saved state.
 */
fun NavGraphBuilder.activitySection() {
    composable<ActivityRoute> { ActivityScreen() }
}

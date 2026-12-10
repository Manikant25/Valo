package com.manikant.valo.feature.assistant.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.assistant.api.AssistantRoute

/**
 * Adds Assistant to the app's NavHost. It is one of the main sections: `:app` draws the top bar and
 * the bottom bar or rail around it, and switches to it with the section's saved state.
 */
fun NavGraphBuilder.assistantSection() {
    composable<AssistantRoute> { AssistantScreen() }
}

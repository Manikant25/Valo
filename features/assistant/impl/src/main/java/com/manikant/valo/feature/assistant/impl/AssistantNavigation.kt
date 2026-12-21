package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.assistant.api.AssistantRoute
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds Assistant to the app's NavHost. It is one of the main sections: `:app` draws the top bar and
 * the bottom bar or rail around it, and switches to it with the section's saved state.
 */
fun NavGraphBuilder.assistantSection() {
    composable<AssistantRoute> {
        val viewModel: ChatViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        // Tool results are written in the numbering the user reads everywhere else.
        val numbering = LocalNumberingStyle.current
        AssistantScreen(
            state = state,
            onInputChange = viewModel::onInputChange,
            onSend = { viewModel.send(numbering) },
            onSuggestion = { viewModel.ask(it, numbering) },
            onStop = viewModel::stop,
            onClear = viewModel::clear,
            onEditFilter = { id, concept, excluded -> viewModel.editFilter(id, concept, excluded, numbering) },
        )
    }
}

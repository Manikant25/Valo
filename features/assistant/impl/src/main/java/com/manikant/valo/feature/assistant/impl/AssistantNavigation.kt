package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.assistant.api.WhatValoKnowsRoute
import org.koin.compose.viewmodel.koinViewModel

/**
 * Adds Assistant to the app's NavHost. [AssistantRoute] is one of the main sections: `:app` draws
 * the top bar and the bottom bar or rail around it, and switches to it with the section's saved
 * state. [WhatValoKnowsRoute] (K-04) opens from the chat ([onOpenWhatValoKnows]) as a full screen
 * with a back arrow ([onBack]).
 */
fun NavGraphBuilder.assistantSection(onOpenWhatValoKnows: () -> Unit, onBack: () -> Unit) {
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
            onOpenWhatValoKnows = onOpenWhatValoKnows,
        )
    }
    composable<WhatValoKnowsRoute> {
        val viewModel: WhatValoKnowsViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        ValoScaffold(title = stringResource(R.string.assistant_what_valo_knows), onBack = onBack) { padding ->
            WhatValoKnowsScreen(
                state = state,
                actions = WhatValoKnowsActions(
                    onAdd = viewModel::add,
                    onUpdate = viewModel::update,
                    onDelete = viewModel::delete,
                    onForgetAll = viewModel::forgetAll,
                ),
                modifier = Modifier.padding(padding),
            )
        }
    }
}

/** Opens K-04 "What Valo knows" as a full screen. */
fun NavController.navigateToWhatValoKnows() = navigate(WhatValoKnowsRoute) { launchSingleTop = true }

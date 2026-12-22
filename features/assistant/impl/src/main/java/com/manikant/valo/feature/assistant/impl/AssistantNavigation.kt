package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import com.manikant.valo.feature.assistant.api.WhatValoKnowsRoute
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Adds Assistant to the app's NavHost. [AssistantRoute] is one of the main sections: `:app` draws
 * the top bar and the bottom bar or rail around it, and switches to it with the section's saved
 * state. [WhatValoKnowsRoute] (K-04) and [ScamCheckRoute] (K-03) open from the chat's menu
 * ([onOpenWhatValoKnows], [onOpenScamCheck]) as full screens with a back arrow ([onBack]); K-03
 * also opens when a message is shared to Valo (W-03).
 */
fun NavGraphBuilder.assistantSection(
    onOpenWhatValoKnows: () -> Unit,
    onOpenScamCheck: () -> Unit,
    onBack: () -> Unit,
) {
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
            onOpenScamCheck = onOpenScamCheck,
        )
    }
    composable<ScamCheckRoute> { entry ->
        val shared = entry.toRoute<ScamCheckRoute>().text
        val viewModel: ScamCheckViewModel = koinViewModel { parametersOf(shared) }
        val state by viewModel.state.collectAsStateWithLifecycle()
        ValoScaffold(title = stringResource(R.string.scam_check_title), onBack = onBack) { padding ->
            ScamCheckScreen(
                state = state,
                onTextChange = viewModel::onTextChange,
                onCheck = viewModel::check,
                modifier = Modifier.padding(padding),
            )
        }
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

/** Opens K-03 scam check as a full screen, with a [shared] message (W-03) checked at once. */
fun NavController.navigateToScamCheck(shared: String? = null) = navigate(ScamCheckRoute(shared))

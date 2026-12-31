package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.assistant.api.ChatHistoryRoute
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import com.manikant.valo.feature.assistant.api.WhatValoKnowsRoute
import com.manikant.valo.feature.assistant.impl.notify.AnswerPermissionOffer
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Adds Assistant to the app's NavHost. [AssistantRoute] is one of the main sections: `:app` draws
 * the top bar and the bottom bar or rail around it, and switches to it with the section's saved
 * state. [WhatValoKnowsRoute] (K-04) and [ScamCheckRoute] (K-03) open from the chat's menu
 * ([onOpenWhatValoKnows], [onOpenScamCheck]) as full screens with a back arrow ([onBack]); K-03
 * also opens when a message is shared to Valo (W-03). [ChatHistoryRoute] opens from the chat's
 * history button ([onOpenChatHistory]); opening a conversation there goes back to the chat.
 * [onOpenBrain] opens Settings → Valo's brain from Valo Lite's download button (#243 QA-23).
 */
fun NavGraphBuilder.assistantSection(
    onOpenWhatValoKnows: () -> Unit,
    onOpenScamCheck: () -> Unit,
    onOpenChatHistory: () -> Unit,
    onBack: () -> Unit,
    onOpenBrain: () -> Unit = {},
) {
    composable<AssistantRoute> { ChatDestination(onOpenWhatValoKnows, onOpenScamCheck, onOpenChatHistory, onOpenBrain) }
    chatHistoryScreen(onBack)
    composable<ScamCheckRoute> { entry ->
        val shared = entry.toRoute<ScamCheckRoute>().text
        val viewModel: ScamCheckViewModel = koinViewModel { parametersOf(shared) }
        val state by viewModel.state.collectAsStateWithLifecycle()
        ValoScaffold(title = stringResource(R.string.scam_check_title), onBack = onBack) { padding ->
            ScamCheckScreen(
                state = state,
                onTextChange = viewModel::onTextChange,
                onCheck = viewModel::check,
                contentPadding = padding,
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

/**
 * The chat with its mic and read-aloud (#304, [chatSpeech]): anything the user does with the
 * question (typing, sending, a suggestion, another chat) stops listening and reading first.
 */
@Composable
private fun ChatDestination(
    onOpenWhatValoKnows: () -> Unit,
    onOpenScamCheck: () -> Unit,
    onOpenChatHistory: () -> Unit,
    onOpenBrain: () -> Unit,
) {
    val viewModel: ChatViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val speech = chatSpeech(viewModel, state)
    // On screen: the open conversation's "answer ready" notice has been seen (#292).
    LifecycleResumeEffect(state.conversationId) {
        viewModel.onScreenShown()
        onPauseOrDispose {}
    }
    // Back after leaving a question running: offer, once, to say when answers are ready.
    AnswerPermissionOffer(state.leftRunning, onSeen = viewModel::onLeftRunningSeen)
    // Tool results are written in the numbering the user reads everywhere else.
    val numbering = LocalNumberingStyle.current
    AssistantScreen(
        state = state,
        onInputChange = {
            speech.onTyped(it)
            viewModel.onInputChange(it)
        },
        onSend = {
            if (state.canSend) speech.onQuestion(true)
            viewModel.send(numbering)
        },
        onSuggestion = { question ->
            speech.onQuestion(false)
            viewModel.ask(question, numbering)
        },
        onStop = viewModel::stop,
        onClear = {
            speech.quiet()
            viewModel.clear()
        },
        onEditFilter = { id, concept, excluded -> viewModel.editFilter(id, concept, excluded, numbering) },
        onOpenWhatValoKnows = onOpenWhatValoKnows,
        onOpenScamCheck = onOpenScamCheck,
        onNewChat = {
            speech.quiet()
            viewModel.newChat()
        },
        onOpenHistory = onOpenChatHistory,
        onDownloadModel = onOpenBrain,
        speech = speech.ui,
    )
}

/** The chat history; opening a conversation hands it to the chat and goes back to it. */
private fun NavGraphBuilder.chatHistoryScreen(onBack: () -> Unit) {
    composable<ChatHistoryRoute> {
        val viewModel: ChatHistoryViewModel = koinViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        ValoScaffold(
            title = stringResource(R.string.chat_history_title),
            onBack = onBack,
            actions = { ChatHistoryMenu(enabled = !state.isEmpty, onDeleteAll = viewModel::deleteAll) },
        ) { padding ->
            ChatHistoryScreen(
                state = state,
                actions = ChatHistoryActions(
                    onQueryChange = viewModel::onQueryChange,
                    onOpen = { id ->
                        viewModel.open(id)
                        onBack()
                    },
                    onDelete = viewModel::delete,
                    onUndo = viewModel::undo,
                    onUndoGone = viewModel::undoGone,
                    onDeleteAll = viewModel::deleteAll,
                ),
                modifier = Modifier.padding(padding),
            )
        }
    }
}

/** Opens the chat history as a full screen. */
fun NavController.navigateToChatHistory() = navigate(ChatHistoryRoute) { launchSingleTop = true }

/** Opens K-04 "What Valo knows" as a full screen. */
fun NavController.navigateToWhatValoKnows() = navigate(WhatValoKnowsRoute) { launchSingleTop = true }

/** Opens K-03 scam check as a full screen, with a [shared] message (W-03) checked at once. */
fun NavController.navigateToScamCheck(shared: String? = null) = navigate(ScamCheckRoute(shared))

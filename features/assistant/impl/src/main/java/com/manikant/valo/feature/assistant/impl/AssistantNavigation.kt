package com.manikant.valo.feature.assistant.impl

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.assistant.api.AssistantRoute
import com.manikant.valo.feature.assistant.api.ChatHistoryRoute
import com.manikant.valo.feature.assistant.api.ScamCheckRoute
import com.manikant.valo.feature.assistant.api.WhatValoKnowsRoute
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Adds Assistant to the app's NavHost. [AssistantRoute] is one of the main sections: `:app` draws
 * the top bar and the bottom bar or rail around it, and switches to it with the section's saved
 * state. [WhatValoKnowsRoute] (K-04) and [ScamCheckRoute] (K-03) open from the chat's menu
 * ([onOpenWhatValoKnows], [onOpenScamCheck]) as full screens with a back arrow ([onBack]); K-03
 * also opens when a message is shared to Valo (W-03). [ChatHistoryRoute] opens from the chat's
 * history button ([onOpenChatHistory]); opening a conversation there goes back to the chat.
 */
fun NavGraphBuilder.assistantSection(
    onOpenWhatValoKnows: () -> Unit,
    onOpenScamCheck: () -> Unit,
    onOpenChatHistory: () -> Unit,
    onBack: () -> Unit,
) {
    composable<AssistantRoute> { ChatDestination(onOpenWhatValoKnows, onOpenScamCheck, onOpenChatHistory) }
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
 * The chat with its mic (#304): spoken words fill the question field, and anything else the user
 * does with the question (typing, sending, a suggestion, another chat) stops listening. The
 * microphone permission is asked for just in time, after a rationale, and the microphone is let go
 * whenever the screen stops.
 */
@Composable
private fun ChatDestination(
    onOpenWhatValoKnows: () -> Unit,
    onOpenScamCheck: () -> Unit,
    onOpenChatHistory: () -> Unit,
) {
    val viewModel: ChatViewModel = koinViewModel()
    val voiceModel: ChatVoiceViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voice by voiceModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        voiceModel.onMicPermission(granted)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { voiceModel.cancel() }
    LaunchedEffect(voiceModel) { voiceModel.question.collect(viewModel::onInputChange) }
    VoiceHaptics(voiceModel)
    // Tool results are written in the numbering the user reads everywhere else.
    val numbering = LocalNumberingStyle.current
    // Whatever moves the question on lets go of the microphone first.
    val thenStopListening = { action: () -> Unit ->
        {
            voiceModel.cancel()
            action()
        }
    }
    AssistantScreen(
        state = state,
        onInputChange = {
            voiceModel.onTyped()
            viewModel.onInputChange(it)
        },
        onSend = thenStopListening { viewModel.send(numbering) },
        onSuggestion = { question -> thenStopListening { viewModel.ask(question, numbering) }() },
        onStop = viewModel::stop,
        onClear = thenStopListening(viewModel::clear),
        onEditFilter = { id, concept, excluded -> viewModel.editFilter(id, concept, excluded, numbering) },
        onOpenWhatValoKnows = onOpenWhatValoKnows,
        onOpenScamCheck = onOpenScamCheck,
        onNewChat = thenStopListening(viewModel::newChat),
        onOpenHistory = onOpenChatHistory,
        voice = voice,
        voiceActions = ChatVoiceActions(
            onMicTap = { voiceModel.onMicTap(micAllowed(context), state.input) },
            onMicContinue = {
                voiceModel.onMicRationaleClosed()
                permission.launch(Manifest.permission.RECORD_AUDIO)
            },
            onMicNotNow = voiceModel::onMicRationaleClosed,
            onOpenSettings = { context.startActivity(appSettings(context)) },
            onDismissProblem = voiceModel::onDismissProblem,
        ),
    )
}

/** Listening starts with a tick, words in the field confirm, and voice that fails rejects. */
@Composable
private fun VoiceHaptics(voiceModel: ChatVoiceViewModel) {
    val haptics = LocalValoHaptics.current
    LaunchedEffect(voiceModel, haptics) {
        voiceModel.feedback.collect { feedback ->
            haptics.perform(
                when (feedback) {
                    ChatVoiceFeedback.LISTENING -> ValoHapticEvent.Tick
                    ChatVoiceFeedback.HEARD -> ValoHapticEvent.Confirm
                    ChatVoiceFeedback.PROBLEM -> ValoHapticEvent.Reject
                },
            )
        }
    }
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

package com.manikant.valo.feature.assistant.impl

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import org.koin.compose.viewmodel.koinViewModel

/** The chat's speech parts for the screen (#304): the mic, and reading answers aloud. */
internal class ChatSpeechUi(
    val voice: ChatVoiceUiState = ChatVoiceUiState(),
    val voiceActions: ChatVoiceActions = ChatVoiceActions(),
    val readAloud: ReadAloudUiState = ReadAloudUiState(),
    val readAloudActions: ReadAloudActions = ReadAloudActions(),
)

/** [ui] wired to its ViewModels, and what the chat's own actions must tell them. */
internal class ChatSpeech(
    val ui: ChatSpeechUi,
    /** The user typed in the question field: stop listening and reading. */
    val onTyped: (String) -> Unit,
    /**
     * A question is going, [fromField] (its words may have come from the mic) or a suggestion: stop
     * listening, and read the answer aloud when the question was spoken and the switch is on.
     */
    val onQuestion: (fromField: Boolean) -> Unit,
    /** The chat moved on another way (a new chat, cleared): stop listening and reading. */
    val quiet: () -> Unit,
)

/**
 * The chat's mic and read-aloud for [chat] (#304). Spoken words fill the question field; a
 * question that came from the mic gets its answer read aloud when "Read answers aloud" is on.
 * The microphone permission is asked for just in time, after a rationale, and the microphone and
 * the voice are let go whenever the screen stops.
 */
@Composable
internal fun chatSpeech(chat: ChatViewModel, state: ChatUiState): ChatSpeech {
    val voiceModel: ChatVoiceViewModel = koinViewModel()
    val readModel: ChatReadAloudViewModel = koinViewModel()
    val voice by voiceModel.state.collectAsStateWithLifecycle()
    val readAloud by readModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Whether the mic put words in the question being written: its answer may be read aloud.
    var spoken by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        voiceModel.cancel()
        readModel.stop()
    }
    LaunchedEffect(voiceModel) {
        voiceModel.question.collect { text ->
            spoken = true
            chat.onInputChange(text)
        }
    }
    VoiceHaptics(voiceModel)
    val quiet = {
        voiceModel.cancel()
        readModel.stop()
    }
    val ui = ChatSpeechUi(
        voice = voice,
        voiceActions = voiceActions(voiceModel, input = state.input, beforeListening = readModel::stop),
        readAloud = readAloud,
        readAloudActions = ReadAloudActions(
            onToggle = { id, text ->
                voiceModel.cancel()
                readModel.onToggle(id, text)
            },
            onAutoReadChange = readModel::onAutoReadChange,
            onAnswerFinished = readModel::onAnswerFinished,
            onDismissProblem = readModel::onDismissProblem,
            onOpenVoiceSettings = { openVoiceSettings(context) },
        ),
    )
    return ChatSpeech(
        ui = ui,
        onTyped = { text ->
            quiet()
            if (text.isBlank()) spoken = false
        },
        onQuestion = { fromField ->
            voiceModel.cancel()
            readModel.onQuestionSent(spoken = fromField && spoken, lastId = state.messages.lastOrNull()?.id ?: -1L)
            spoken = false
        },
        quiet = quiet,
    )
}

/**
 * The mic's actions: a tap listens after the field's [input] (once [beforeListening] has run), or
 * shows the rationale, whose Continue opens the system's microphone prompt.
 */
@Composable
private fun voiceActions(voiceModel: ChatVoiceViewModel, input: String, beforeListening: () -> Unit): ChatVoiceActions {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        voiceModel.onMicPermission(granted)
    }
    return ChatVoiceActions(
        onMicTap = {
            beforeListening()
            voiceModel.onMicTap(micAllowed(context), input)
        },
        onMicContinue = {
            voiceModel.onMicRationaleClosed()
            permission.launch(Manifest.permission.RECORD_AUDIO)
        },
        onMicNotNow = voiceModel::onMicRationaleClosed,
        onOpenSettings = { context.startActivity(appSettings(context)) },
        onDismissProblem = voiceModel::onDismissProblem,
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

/**
 * Tells [onFinished] when the newest answer finishes (not when it was stopped), with its text as
 * shown; once per answer, and again for the last answer when the chat opens.
 */
@Composable
internal fun AnswerFinishedEffect(state: ChatUiState, onFinished: (Long, String) -> Unit) {
    val last = state.messages.lastOrNull() as? ChatMessage.FromValo ?: return
    if (last.streaming || last.stopped) return
    val text = answerText(last)
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(last.id) { finished(last.id, text) }
}

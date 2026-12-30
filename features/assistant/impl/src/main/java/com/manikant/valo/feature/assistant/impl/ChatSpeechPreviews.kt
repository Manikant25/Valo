package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.Composable
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.data.speech.SpeechFailure
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews

// K-01's mic (#304): words arriving, the rationale before the system prompt, and a phone without
// on-device speech.

@ValoPreviews
@Composable
private fun AssistantListeningPreview() {
    ValoPreviewTheme {
        SpeechPreview(
            AssistantPreviewData.empty.copy(input = "How much did I spend on"),
            ChatSpeechUi(voice = ChatVoiceUiState(status = ChatVoiceStatus.HEARING)),
        )
    }
}

@ValoPreviews
@Composable
private fun AssistantMicRationalePreview() {
    ValoPreviewTheme {
        SpeechPreview(AssistantPreviewData.empty, ChatSpeechUi(voice = ChatVoiceUiState(askForMic = true)))
    }
}

@ValoPreviews
@Composable
private fun AssistantNoSpeechPreview() {
    ValoPreviewTheme {
        SpeechPreview(
            AssistantPreviewData.answered,
            ChatSpeechUi(voice = ChatVoiceUiState(problem = VoiceFailure.NO_RECOGNIZER)),
        )
    }
}

// Reading an answer aloud, and a phone with no offline voice.

@ValoPreviews
@Composable
private fun AssistantReadingAloudPreview() {
    ValoPreviewTheme {
        SpeechPreview(AssistantPreviewData.answered, ChatSpeechUi(readAloud = ReadAloudUiState(speakingId = 1)))
    }
}

@ValoPreviews
@Composable
private fun AssistantNoOfflineVoicePreview() {
    ValoPreviewTheme {
        SpeechPreview(
            AssistantPreviewData.answered,
            ChatSpeechUi(readAloud = ReadAloudUiState(problem = SpeechFailure.NO_OFFLINE_VOICE)),
        )
    }
}

@Composable
private fun SpeechPreview(state: ChatUiState, speech: ChatSpeechUi) {
    AssistantScreen(
        state,
        onInputChange = {},
        onSend = {},
        onSuggestion = {},
        onStop = {},
        onClear = {},
        onEditFilter = { _, _, _ -> },
        speech = speech,
    )
}

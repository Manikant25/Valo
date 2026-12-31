package com.manikant.valo.feature.assistant.impl

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.quickadd.VoiceFailure
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatVoiceScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private var micTaps = 0
    private var continued = 0
    private var notNow = 0
    private var settings = 0
    private var dismissed = 0

    private fun show(state: ChatUiState = AssistantPreviewData.empty, voice: ChatVoiceUiState) = rule.setContent {
        ValoTheme {
            AssistantScreen(
                state = state,
                onInputChange = {},
                onSend = {},
                onSuggestion = {},
                onStop = {},
                onClear = {},
                onEditFilter = { _, _, _ -> },
                speech = ChatSpeechUi(
                    voice = voice,
                    voiceActions = ChatVoiceActions(
                        onMicTap = { micTaps++ },
                        onMicContinue = { continued++ },
                        onMicNotNow = { notNow++ },
                        onOpenSettings = { settings++ },
                        onDismissProblem = { dismissed++ },
                    ),
                ),
            )
        }
    }

    @Test
    fun `the mic sits in the question field and taps through`() {
        show(voice = ChatVoiceUiState())
        rule.onNodeWithContentDescription("Ask by voice").performClick()
        assertEquals(1, micTaps)
        rule.onNodeWithTag(CHAT_VOICE_HINT_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun `while listening the mic stops, the hint says the audio stays here, and suggestions step aside`() {
        show(voice = ChatVoiceUiState(status = ChatVoiceStatus.LISTENING))
        rule.onNodeWithText("Listening…").assertExists()
        rule.onNodeWithTag(CHAT_VOICE_HINT_TEST_TAG).assertExists()
        rule.onNodeWithText("How much did I spend this month?").assertDoesNotExist()
        rule.onNodeWithContentDescription("Stop listening").performClick()
        assertEquals(1, micTaps)
    }

    @Test
    fun `the rationale comes before the system prompt`() {
        show(voice = ChatVoiceUiState(askForMic = true))
        rule.onNodeWithText("Ask by voice?").assertExists()
        rule.onNodeWithText("Continue").performClick()
        rule.onNodeWithText("Not now").performClick()
        assertEquals(1, continued)
        assertEquals(1, notNow)
    }

    @Test
    fun `a refused microphone offers Settings, and the banner can be closed`() {
        show(voice = ChatVoiceUiState(problem = VoiceFailure.PERMISSION_DENIED))
        rule.onNodeWithText("Open Settings").performClick()
        rule.onNodeWithContentDescription("Dismiss").performClick()
        assertEquals(1, settings)
        assertEquals(1, dismissed)
    }

    @Test
    fun `nothing heard offers another try`() {
        show(voice = ChatVoiceUiState(problem = VoiceFailure.NO_MATCH))
        rule.onNodeWithText("I didn’t catch that. Try again, or type it.").assertExists()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(1, micTaps)
    }

    @Test
    fun `while Valo rests the mic works like the field, for Valo Lite`() {
        // #243 QA-23: without the model Valo Lite still answers, spoken questions too.
        show(AssistantPreviewData.resting, ChatVoiceUiState(problem = VoiceFailure.NO_MATCH))
        rule.onNodeWithTag(CHAT_MIC_TEST_TAG).assertIsEnabled()
        rule.onNodeWithTag(CHAT_VOICE_PROBLEM_TEST_TAG).assertExists()
    }
}

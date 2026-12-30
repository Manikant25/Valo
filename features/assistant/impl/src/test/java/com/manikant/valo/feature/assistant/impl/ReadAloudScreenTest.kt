package com.manikant.valo.feature.assistant.impl

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.speech.SpeechFailure
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReadAloudScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val toggled = mutableListOf<Pair<Long, String>>()
    private val autoRead = mutableListOf<Boolean>()
    private val finished = mutableListOf<Long>()
    private var voiceSettings = 0
    private var dismissed = 0

    private fun show(state: ChatUiState, readAloud: ReadAloudUiState = ReadAloudUiState()) = rule.setContent {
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
                    readAloud = readAloud,
                    readAloudActions = ReadAloudActions(
                        onToggle = { id, text -> toggled += id to text },
                        onAutoReadChange = { autoRead += it },
                        onAnswerFinished = { id, _ -> finished += id },
                        onDismissProblem = { dismissed++ },
                        onOpenVoiceSettings = { voiceSettings++ },
                    ),
                ),
            )
        }
    }

    private val answer = ChatMessage.FromValo(1, text = "You spent **₹500** on food.", streaming = false)

    @Test
    fun `a finished answer's speaker reads its text`() {
        show(ChatUiState(messages = listOf(ChatMessage.FromUser(0, "Food?"), answer)))
        rule.onNodeWithContentDescription("Read aloud").performScrollTo().performClick()
        assertEquals(listOf(1L to "You spent **₹500** on food."), toggled)
    }

    @Test
    fun `while it is read the speaker becomes stop`() {
        show(ChatUiState(messages = listOf(answer)), ReadAloudUiState(speakingId = 1))
        rule.onNodeWithContentDescription("Stop reading").performScrollTo().performClick()
        assertEquals(1L, toggled.single().first)
    }

    @Test
    fun `an answer still being written has no speaker and isn't finished`() {
        show(ChatUiState(messages = listOf(answer.copy(streaming = true))))
        rule.onNodeWithTag(CHAT_READ_ALOUD_TEST_TAG).assertDoesNotExist()
        rule.waitForIdle()
        assertTrue(finished.isEmpty())
    }

    @Test
    fun `the newest finished answer is reported once, a stopped one isn't`() {
        show(ChatUiState(messages = listOf(answer)))
        rule.waitForIdle()
        assertEquals(listOf(1L), finished)
    }

    @Test
    fun `a stopped answer isn't reported as finished`() {
        show(ChatUiState(messages = listOf(answer.copy(stopped = true))))
        rule.waitForIdle()
        assertTrue(finished.isEmpty())
    }

    @Test
    fun `the menu switches reading answers aloud on and shows when it is on`() {
        show(AssistantPreviewData.empty)
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Read answers aloud").performClick()
        assertEquals(listOf(true), autoRead)

        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithTag(CHAT_AUTO_READ_TEST_TAG)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Off"))
    }

    @Test
    fun `no offline voice offers the voice settings`() {
        show(AssistantPreviewData.answered, ReadAloudUiState(problem = SpeechFailure.NO_OFFLINE_VOICE))
        rule.onNodeWithText("Voice settings").performClick()
        rule.onNodeWithTag(CHAT_READ_ALOUD_PROBLEM_TEST_TAG).assertExists()
        assertEquals(1, voiceSettings)
    }

    @Test
    fun `an engine failure can be closed`() {
        show(AssistantPreviewData.answered, ReadAloudUiState(problem = SpeechFailure.ENGINE_ERROR))
        rule.onNodeWithContentDescription("Dismiss").performClick()
        assertEquals(1, dismissed)
    }
}

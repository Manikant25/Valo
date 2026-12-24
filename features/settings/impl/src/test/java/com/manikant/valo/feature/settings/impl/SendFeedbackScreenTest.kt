package com.manikant.valo.feature.settings.impl

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SendFeedbackScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var shared = 0
    private var opened = 0

    private fun show(state: SendFeedbackUiState) = compose.setContent {
        ValoTheme {
            SendFeedbackScreen(state = state, onNoteChange = {}, onShare = { shared++ }, onClear = {}, onBack = {})
        }
    }

    @Test
    fun listsTheReportsAndShares() {
        show(SendFeedbackUiState(SendFeedbackPreviewData.reports, note = ""))

        compose.onNodeWithText("3 reports saved on this phone").assertIsDisplayed()
        compose.onNodeWithText("Something is counted twice").assertIsDisplayed()
        compose.onNodeWithText("Please don't type amounts, card or account numbers, or paste messages.")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithTag(SEND_FEEDBACK_SHARE_TAG).performScrollTo().performClick()
        assertEquals(1, shared)
    }

    @Test
    fun warnsAboutAnAmountInTheNote() {
        show(SendFeedbackUiState(SendFeedbackPreviewData.reports, note = "It took 1,200 twice"))

        compose.onNodeWithText("This looks like it has an amount. Take it out unless you mean to share it.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun nothingToShareWithoutReportsOrANote() {
        show(SendFeedbackUiState(emptyList(), note = ""))

        compose.onNodeWithTag(SEND_FEEDBACK_SHARE_TAG).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag(SEND_FEEDBACK_CLEAR_TAG).assertDoesNotExist()
    }

    @Test
    fun settingsOpensSendFeedback() {
        compose.setContent { ValoTheme { SettingsScreen(onBack = {}, onOpenFeedback = { opened++ }) } }

        compose.onNodeWithTag(SETTINGS_FEEDBACK_TAG).performScrollTo().performClick()
        assertEquals(1, opened)
    }
}

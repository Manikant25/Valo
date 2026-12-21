package com.manikant.valo.feature.assistant.impl

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AssistantScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private var stopped = 0
    private var suggested: String? = null
    private var edited: Triple<Long, String, Set<String>>? = null
    private var openedNotes = 0

    private fun show(state: ChatUiState) = rule.setContent {
        ValoTheme {
            AssistantScreen(
                state = state,
                onInputChange = {},
                onSend = {},
                onSuggestion = { suggested = it },
                onStop = { stopped++ },
                onClear = {},
                onEditFilter = { id, concept, excluded -> edited = Triple(id, concept, excluded) },
                onOpenWhatValoKnows = { openedNotes++ },
            )
        }
    }

    @Test
    fun `a fuzzy answer shows its filter, and editing it works the answer out again`() {
        show(AssistantPreviewData.fuzzy)
        rule.onNodeWithText("Included: Food delivery, Dining out, Groceries · Edit").performClick()
        rule.onNodeWithText("What counts as “food”").assertExists()
        rule.onNodeWithText("Groceries").performClick()
        rule.onNodeWithText("Update answer").performClick()
        assertEquals(Triple(1L, "food", setOf("groceries")), edited)
    }

    @Test
    fun `a saved note is confirmed and opens what Valo knows`() {
        val saved = ChatMessage.FromValo(1, streaming = false, savedNote = "8,000 to Ramesh is rent")
        show(ChatUiState(messages = listOf(ChatMessage.FromUser(0, "Remember that 8,000 to Ramesh is rent"), saved)))
        rule.onNodeWithText("Noted. I'll keep this in mind: “8,000 to Ramesh is rent”").assertExists()
        rule.onNodeWithText("How Valo got this").assertDoesNotExist()
        rule.onNodeWithText("See what Valo knows").performClick()
        rule.onNodeWithText("What Valo knows").performClick()
        assertEquals(2, openedNotes)
    }

    @Test
    fun `an answer without fuzzy words has no filter chip`() {
        show(AssistantPreviewData.answered)
        rule.onNodeWithText("Included:", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an answer says what it is based on and opens how Valo got it`() {
        show(AssistantPreviewData.answered)
        rule.onNodeWithText("Based on 42 transactions · 92% of spending accounted for").assertExists()
        rule.onNodeWithText("How Valo got this").performClick()
        rule.onNodeWithText("1. Looked up your spending").assertExists()
        rule.onNodeWithText("For 1 Dec – 19 Dec").assertExists()
        rule.onNodeWithText("Grouped by category").assertExists()
    }

    @Test
    fun `while a tool runs Valo is checking and the stop button ends it`() {
        show(AssistantPreviewData.checking)
        rule.onNodeWithText("Checking your data…").assertExists()
        rule.onNodeWithContentDescription("Stop").performClick()
        assertEquals(1, stopped)
    }

    @Test
    fun `an empty chat introduces Valo and offers questions`() {
        show(AssistantPreviewData.empty)
        rule.onNodeWithText("I run on this phone, not in the cloud. Try me in airplane mode.").assertExists()
        rule.onNodeWithText("What do I owe on my cards?").performClick()
        assertEquals("What do I owe on my cards?", suggested)
    }

    @Test
    fun `resting, the banner says why and nothing can be sent`() {
        show(AssistantPreviewData.resting)
        rule.onNodeWithText("Download Valo's brain for open questions.").assertExists()
        rule.onNodeWithText("Resting").assertExists()
        rule.onNodeWithContentDescription("Send").assertIsNotEnabled()
    }

    @Test
    fun `a failed answer explains itself in Valo's words`() {
        show(AssistantPreviewData.failed)
        rule.onNodeWithText("I couldn't work that out. Try asking another way.").assertExists()
    }
}

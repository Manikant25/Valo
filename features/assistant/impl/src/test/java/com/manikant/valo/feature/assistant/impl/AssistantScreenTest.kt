package com.manikant.valo.feature.assistant.impl

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.ai.assistant.Grounding
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.tools.ToolCall
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
    private var openedScamCheck = 0
    private var cleared = 0
    private var newChats = 0
    private var openedHistory = 0

    private fun show(state: ChatUiState) = rule.setContent {
        ValoTheme {
            AssistantScreen(
                state = state,
                onInputChange = {},
                onSend = {},
                onSuggestion = { suggested = it },
                onStop = { stopped++ },
                onClear = { cleared++ },
                onEditFilter = { id, concept, excluded -> edited = Triple(id, concept, excluded) },
                onOpenWhatValoKnows = { openedNotes++ },
                onOpenScamCheck = { openedScamCheck++ },
                onNewChat = { newChats++ },
                onOpenHistory = { openedHistory++ },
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
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("What Valo knows").performClick()
        assertEquals(2, openedNotes)
    }

    @Test
    fun `the header opens the chat history, and offers a new chat once there are messages`() {
        show(AssistantPreviewData.answered)
        rule.onNodeWithContentDescription("Chat history").performClick()
        rule.onNodeWithContentDescription("New chat").performClick()
        assertEquals(1, openedHistory)
        assertEquals(1, newChats)
    }

    @Test
    fun `an empty chat has the history button but no new chat`() {
        show(AssistantPreviewData.empty)
        rule.onNodeWithContentDescription("Chat history").assertExists()
        rule.onNodeWithContentDescription("New chat").assertDoesNotExist()
    }

    @Test
    fun `the header's menu opens scam check, and clears only a chat that has messages`() {
        show(AssistantPreviewData.empty)
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Clear chat").assertDoesNotExist()
        rule.onNodeWithText("Check a message").performClick()
        assertEquals(1, openedScamCheck)
    }

    @Test
    fun `clear chat is in the header's menu`() {
        show(AssistantPreviewData.answered)
        rule.onNodeWithContentDescription("More").performClick()
        rule.onNodeWithText("Clear chat").performClick()
        assertEquals(1, cleared)
    }

    @Test
    fun `a stopped message shows the fixed text, never the model's`() {
        val messages = listOf(
            ChatMessage.FromUser(0, "Should I invest in gold?"),
            ChatMessage.FromValo(
                1,
                streaming = false,
                guarded = GateVerdict.OutOfScope(AdviceTopic.INVESTMENT),
                scamHelp = ScamText.GENERIC,
            ),
            ChatMessage.FromUser(2, "Should I share my OTP?"),
            ChatMessage.FromValo(
                3,
                streaming = false,
                guarded = GateVerdict.Scam("share-secret-question"),
                scamHelp = ScamText("scam_help_in", "1930", "cybercrime.gov.in"),
            ),
        )
        show(ChatUiState(messages = messages))
        rule.onNodeWithText("I can't give investment advice", substring = true).assertExists()
        rule.onNodeWithText("To report it, call 1930 or go to cybercrime.gov.in.", substring = true).assertExists()
    }

    @Test
    fun `a template answer says it shows the figures as found`() {
        val template = ChatMessage.FromValo(
            1,
            text = "Here's what I found:\n• Total: ₹2,500",
            streaming = false,
            grounding = Grounding.TEMPLATE,
        )
        show(ChatUiState(messages = listOf(ChatMessage.FromUser(0, "Kitna?"), template)))
        rule.onNodeWithText("I couldn't word this reliably, so these are the figures exactly as I found them.")
            .assertExists()
    }

    @Test
    fun `an answer without fuzzy words has no filter chip`() {
        show(AssistantPreviewData.answered)
        rule.onNodeWithText("Included:", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a spend answer gets its result card, which carries what the footer said`() {
        show(AssistantPreviewData.answered)
        rule.onNodeWithText("Spent").assertExists()
        rule.onNodeWithText("₹21,300").assertExists()
        rule.onNodeWithText("Based on 42 transactions · 92% of spending accounted for").assertExists()
        rule.onNodeWithText("Travel", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("₹8,500", useUnmergedTree = true).assertExists()
        // The bubble's own footer leaves the basis and "How Valo got this" to the card.
        rule.onAllNodesWithText("How Valo got this").assertCountEquals(1)
    }

    @Test
    fun `a comparison answer shows both periods and the change`() {
        val run = ToolOutcome.Done(
            ToolCall("compare_periods"),
            Json.parseToJsonElement(
                """{"currency": "INR", "view": "spent", "period_a": "1 Dec – 31 Dec", "total_a": "₹64,455.67",
                   "period_b": "1 Nov – 30 Nov", "total_b": "₹74,708.67", "change": "₹10,253 less (14%)",
                   "days_a": 31, "days_b": 30}""",
            ).jsonObject,
        )
        val answer = ChatMessage.FromValo(
            1,
            "Less: ₹10,253 less than November.",
            streaming = false,
            toolRuns = listOf(run),
        )
        show(ChatUiState(messages = listOf(ChatMessage.FromUser(0, "More than last month?"), answer)))
        rule.onNodeWithText("₹10,253 less (14%)").assertExists()
        rule.onNodeWithText("1 Nov – 30 Nov", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("₹74,708.67", useUnmergedTree = true).assertExists()
        rule.onNodeWithText("31 days against 30 days").assertExists()
    }

    @Test
    fun `no card while an answer streams`() {
        val streaming = ChatMessage.FromValo(1, "You spent", toolRuns = listOf(AssistantPreviewData.spendRun))
        show(ChatUiState(messages = listOf(ChatMessage.FromUser(0, "How much?"), streaming)))
        rule.onNodeWithText("Based on 42 transactions", substring = true).assertDoesNotExist()
    }

    @Test
    fun `an answer opens how Valo got it`() {
        show(AssistantPreviewData.answered)
        // Scrolled into view it may sit under the glass composer, so click it by its action.
        rule.onNodeWithText("How Valo got this").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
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
    fun `resting, Valo Lite says what it answers, offers the download and its own questions`() {
        show(AssistantPreviewData.resting)
        rule.onNodeWithText("I'm in Valo Lite", substring = true).assertExists()
        rule.onNodeWithText("Resting").assertExists()
        rule.onNodeWithTag(CHAT_DOWNLOAD_MODEL_TAG).assertExists()
        // Lite's own questions, not the model's: each is one Lite answers.
        rule.onNodeWithText("What's safe to spend?").performClick()
        assertEquals("What's safe to spend?", suggested)
        rule.onNodeWithText("What do I owe on my cards?").assertDoesNotExist()
    }

    @Test
    fun `a question Lite can't answer is declined warmly with the download button`() {
        show(AssistantPreviewData.liteDecline)
        rule.onNodeWithText("I'd love to help with that", substring = true).assertExists()
        // One under the banner, one under the decline.
        assertEquals(2, rule.onAllNodesWithTag(CHAT_DOWNLOAD_MODEL_TAG).fetchSemanticsNodes().size)
    }

    @Test
    fun `a failed answer explains itself in Valo's words`() {
        show(AssistantPreviewData.failed)
        rule.onNodeWithText("I couldn't work that one out. Could you ask it another way?").assertExists()
    }
}

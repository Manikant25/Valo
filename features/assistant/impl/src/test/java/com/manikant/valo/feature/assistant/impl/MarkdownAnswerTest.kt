package com.manikant.valo.feature.assistant.impl

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.ai.assistant.AdviceTopic
import com.manikant.valo.ai.assistant.GateVerdict
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Formatted answers in the bubble (#274): words, never syntax; TalkBack reads tables row by row
 * with their column names and skips bullets; streaming text never shows raw markers. Synthetic data.
 */
@RunWith(AndroidJUnit4::class)
class MarkdownAnswerTest {

    @get:Rule
    val rule = createComposeRule()

    private fun show(message: ChatMessage.FromValo) = rule.setContent {
        ValoTheme { ValoBubble(message, onHowValoGotThis = {}) }
    }

    /** Every text and description TalkBack could read, unmerged. */
    private fun spoken(): List<String> = rule.onAllNodes(isRoot().not(), useUnmergedTree = true).texts()

    private fun SemanticsNodeInteractionCollection.texts(): List<String> = fetchSemanticsNodes().flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    }

    private fun lines(vararg lines: String) = lines.joinToString("\n")

    private fun answer(text: String, streaming: Boolean = false) =
        ChatMessage.FromValo(id = 1, text = text, streaming = streaming)

    @Test
    fun `bold, lists and quotes show their words without symbols`() {
        show(answer(lines("You spent **₹4,024**.", "", "- Rent ₹9,000", "- Food ₹2,100", "", "> One is pending.")))
        rule.onNodeWithText("You spent ₹4,024.").assertExists()
        rule.onNodeWithText("Rent ₹9,000").assertExists()
        rule.onNodeWithText("One is pending.").assertExists()
        val all = spoken()
        assertTrue(all.none { it.contains("**") || it.startsWith("- ") || it.startsWith(">") })
        // A bullet is drawn, not read.
        assertTrue(all.none { it.trim() == "•" || it == "\u00A0" })
    }

    @Test
    fun `TalkBack reads a table by its columns, then row by row with each cell's column`() {
        show(answer(lines("| Month | Spent |", "|---|---:|", "| Nov | ₹12,400 |", "| Dec | **₹13,392** |")))
        rule.onNodeWithContentDescription("Table with columns Month, Spent").assertExists()
        rule.onNodeWithContentDescription("Month: Nov, Spent: ₹12,400").assertExists()
        rule.onNodeWithContentDescription("Month: Dec, Spent: ₹13,392").assertExists()
        assertTrue(spoken().none { it.contains('|') || it.contains("---") })
    }

    @Test
    fun `a streaming answer never shows half-written syntax, and settles into the finished answer`() {
        var text by mutableStateOf("")
        rule.setContent { ValoTheme { ValoBubble(answer(text, streaming = true), onHowValoGotThis = {}) } }
        val full = lines("You spent **₹4,024**.", "", "| Month | Spent |", "|---|---:|", "| Nov | ₹12,400 |", "")
        for (end in 1..full.length) {
            text = full.substring(0, end)
            rule.waitForIdle()
            val shown = spoken()
            assertFalse("at $end: $shown", shown.any { it.contains("**") || it.contains('|') })
        }
        rule.onNodeWithContentDescription("Month: Nov, Spent: ₹12,400").assertExists()
    }

    @Test
    fun `fixed texts stay plain, even with symbols in them`() {
        show(ChatMessage.FromValo(id = 1, streaming = false, guarded = GateVerdict.OutOfScope(AdviceTopic.TAX)))
        // The decline is a fixed, reviewed string: drawn as written, not parsed.
        rule.onAllNodesWithText("tax", substring = true, ignoreCase = true).fetchSemanticsNodes().let {
            assertTrue(it.isNotEmpty())
        }
    }
}

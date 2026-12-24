package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.tools.ToolOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The chart cards: every kind draws (also from a saved chat), lists its figures, and keeps privacy. */
@RunWith(AndroidJUnit4::class)
class ResultCardViewsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun card(run: ToolOutcome.Done): ResultCard = checkNotNull(ResultCard.of(listOf(run)))

    /** The card an answer gets after it was saved with the chat and read back on a later visit. */
    private fun savedCard(run: ToolOutcome.Done): ResultCard {
        val answer = ChatMessage.FromValo(1, "Here it is.", streaming = false, toolRuns = listOf(run))
        val restored = ChatRecords.read(ChatRecords.of(answer)) as ChatMessage.FromValo
        return checkNotNull(restored.card)
    }

    private fun show(cards: List<ResultCard>, hidden: Boolean = false, onHow: () -> Unit = {}) = rule.setContent {
        ValoTheme {
            CompositionLocalProvider(LocalPrivacyMode provides hidden) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    cards.forEach { ResultCardView(it, onHowValoGotThis = onHow, animate = false) }
                }
            }
        }
    }

    @Test
    fun `every kind of card draws from a saved answer, each with its own "How Valo got this"`() {
        val cards = CardFixtures.everyCard.map(::savedCard)
        assertEquals(CardFixtures.everyCard.map { card(it) }, cards)
        show(cards)
        rule.onAllNodesWithText("How Valo got this").assertCountEquals(cards.size)
        rule.onNodeWithText("Spent").assertExists()
        rule.onNodeWithText("Owed on cards").assertExists()
        rule.onNodeWithText("Safe to spend").assertExists()
        rule.onNodeWithText("Can you afford it?").assertExists()
        rule.onNodeWithText("Fees and interest").assertExists()
        rule.onNodeWithText("Not accounted for").assertExists()
        rule.onNodeWithText("Cut by 40%, saved a month").assertExists()
    }

    @Test
    fun `each chart mark reads its label and the tool's figure`() {
        show(listOf(card(CardFixtures.byCategory), card(CardFixtures.owed), card(CardFixtures.unexplained)))
        // Each mark on its own, and again in its chart's full read-out.
        listOf("Rent: ", "2 others: ", "KSTRBK Credit Card ••8148 · Bill unpaid: ", "Cash · Estimated · Not logged: ")
            .forEach { rule.onAllNodesWithContentDescription(it, substring = true).assertCountEquals(2) }
        rule.onNodeWithContentDescription("Rent: rupees twenty four thousand").assertExists()
    }

    @Test
    fun `the list view shows every figure of the chart as the tool wrote it`() {
        show(listOf(card(CardFixtures.byCategory)))
        rule.onNodeWithContentDescription("Show as a list").performScrollTo().performClick()
        listOf("₹24,000", "₹6,844", "₹1,200", "₹64,455.67").forEach { rule.onNodeWithText(it).assertExists() }
        rule.onNodeWithContentDescription("Rent: rupees twenty four thousand").assertDoesNotExist()
        rule.onNodeWithContentDescription("Show as a chart").performClick()
        rule.onNodeWithContentDescription("Rent: rupees twenty four thousand").assertExists()
    }

    @Test
    fun `the footer says what the card is based on and opens how Valo got it`() {
        var opened = 0
        show(listOf(card(CardFixtures.byCategory))) { opened++ }
        rule.onNodeWithText("Based on 73 transactions · 97% of spending accounted for").assertExists()
        rule.onNodeWithText("How Valo got this").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun `a comparison says which way it went in words, with the days when they differ`() {
        show(listOf(card(CardFixtures.compare)))
        rule.onNodeWithText("₹10,253 less (14%)").assertExists()
        rule.onNodeWithText("31 days against 30 days").assertExists()
    }

    @Test
    fun `in privacy mode the cards mask every amount`() {
        show(listOf(card(CardFixtures.byCategory), card(CardFixtures.safe)), hidden = true)
        rule.onNodeWithText("₹64,455.67", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithText("₹25,093", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("Rent: Amount hidden").assertExists()
    }

    @Test
    fun `in privacy mode no amount shows inside a sentence or pill either`() {
        show(listOf(card(CardFixtures.compare), card(CardFixtures.owed), card(CardFixtures.cut)), hidden = true)
        rule.onNodeWithText("14% less", useUnmergedTree = true).assertExists()
        listOf("₹10,253", "₹17,559.85", "₹10,230").forEach {
            rule.onAllNodesWithText(it, substring = true, useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test
    fun `a comparison's change keeps its share and loses its amount`() {
        assertEquals("14% less", maskedChange("₹10,253 less (14%)"))
        assertEquals("3% more", maskedChange("€1.234,50 more (3%)"))
        assertEquals("more", maskedChange("$2,000 more"))
        assertEquals("the same", maskedChange("the same"))
        assertNull(maskedChange("up by ₹2,000"))
    }
}

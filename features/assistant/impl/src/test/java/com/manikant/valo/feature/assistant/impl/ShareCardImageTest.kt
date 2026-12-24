package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.share.ShareChartImage
import com.manikant.valo.core.ui.share.ShareChartOptions
import com.manikant.valo.domain.tools.ToolOutcome
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * D-05: the picture of a result card, drawn the way the share sheet draws it. With the default
 * options no amount the tool gave and no name shows anywhere on it, in text or read-outs.
 */
@RunWith(AndroidJUnit4::class)
class ShareCardImageTest {

    @get:Rule
    val rule = createComposeRule()

    private val shareable =
        (CardFixtures.everyCard + CardFixtures.byMerchant + CardFixtures.safeShort + CardFixtures.affordAbroad)
            .filter { checkNotNull(ResultCard.of(listOf(it))).shareable }

    private fun show(runs: List<ToolOutcome.Done>, options: ShareChartOptions) = rule.setContent {
        ValoTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                runs.forEach { run ->
                    val card = checkNotNull(ResultCard.of(listOf(run)))
                    ShareChartImage(options) {
                        val shown = if (options.showNames) card else card.withoutNames { kind, n -> "$kind $n" }
                        ResultCardView(shown, forImage = true)
                    }
                }
            }
        }
    }

    /** Every string value in the tool results that carries a currency symbol. */
    private val amounts: Set<String> = shareable.flatMap { strings(it.json) }.filter { AMOUNT.containsMatchIn(it) }
        .flatMap { text -> AMOUNT.findAll(text).map { it.value } }.toSet()

    private val names = setOf(
        "Corner Bakery",
        "Lumen Books",
        "KSTRBK Credit Card ••8148",
        "Greenleaf Home Finance",
        "NetNova Broadband",
        "Bazaarly",
        "ZENBNK A/c ••8744",
    )

    private fun strings(element: JsonElement): List<String> = when (element) {
        is JsonObject -> element.values.flatMap(::strings)
        is JsonArray -> element.flatMap(::strings)
        is JsonPrimitive -> if (element.isString) listOf(element.content) else emptyList()
    }

    private fun SemanticsNodeInteractionsProvider.assertNowhere(text: String) {
        onAllNodes(hasText(text, substring = true), useUnmergedTree = true).assertCountEquals(0)
        onAllNodes(hasContentDescription(text, substring = true), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `by default the picture shows no amount and no name`() {
        show(shareable, ShareChartOptions())
        check(amounts.size > 20) { "fixtures lost their amounts: $amounts" }
        amounts.forEach { rule.assertNowhere(it) }
        names.forEach { rule.assertNowhere(it) }
        // The change keeps its share; the stand-ins and the footer show.
        rule.onAllNodesWithText("14% less", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithText("Name 1", substring = true, useUnmergedTree = true).fetchSemanticsNodes().let {
            check(it.isNotEmpty())
        }
        rule.onAllNodesWithText("Made with Valo").assertCountEquals(shareable.size)
    }

    @Test
    fun `the user can choose to show amounts and names`() {
        show(
            listOf(CardFixtures.byMerchant, CardFixtures.compare),
            ShareChartOptions(showAmounts = true, showNames = true),
        )
        rule.onAllNodesWithText("₹9,420", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithText("₹10,253 less (14%)", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodes(hasContentDescription("Corner Bakery", substring = true), useUnmergedTree = true)
            .fetchSemanticsNodes().let { check(it.isNotEmpty()) }
    }

    @Test
    fun `the picture has no buttons`() {
        show(shareable, ShareChartOptions())
        rule.onAllNodesWithText("How Valo got this").assertCountEquals(0)
        rule.onAllNodes(hasContentDescription("Share this chart")).assertCountEquals(0)
        rule.onAllNodes(hasContentDescription("Show as a list")).assertCountEquals(0)
    }

    @Test
    fun `a chart card in the chat has a share button`() {
        var shared = 0
        rule.setContent {
            ValoTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ResultCardView(checkNotNull(ResultCard.of(listOf(CardFixtures.byCategory))), onShare = { shared++ })
                }
            }
        }
        rule.onNodeWithTag(CARD_SHARE_TAG).performScrollTo().performClick()
        assertEquals(1, shared)
    }

    private companion object {
        /** A currency symbol and the figure after it: "₹24,000", "₹7,77,910.20". */
        val AMOUNT = Regex("""[₹$€£][\d.,]+""")
    }
}

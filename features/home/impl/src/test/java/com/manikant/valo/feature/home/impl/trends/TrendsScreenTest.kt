package com.manikant.valo.feature.home.impl.trends

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Trends page: its sections, the chart's ranges and scrubbing, taps that explain, and privacy. */
@RunWith(AndroidJUnit4::class)
class TrendsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private var backs = 0

    private fun show(state: TrendsUiState, hidden: Boolean = false) {
        compose.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalPrivacyMode provides hidden) {
                    TrendsScreen(state, onBack = { backs++ })
                }
            }
        }
    }

    @Test
    fun theHotTrendLeadsAndTheChartOpensOnToday() {
        show(TrendsUiState.Ready(TrendsPreviewData.view))
        compose.onNodeWithText("HOT TODAY").assertIsDisplayed()
        // The hero, and again first in All trends further down.
        compose.onAllNodesWithText("You're 18% ahead of your usual pace").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Spending pace, January").assertIsDisplayed()
        compose.onNodeWithText("₹22,400").assertIsDisplayed()
        compose.onNodeWithText("by 12 Jan").assertIsDisplayed()
        compose.onNodeWithText("+18% vs usual").assertIsDisplayed()
    }

    @Test
    fun draggingAlongTheChartReadsAnotherDayAndPastTodayIsAtThisPace() {
        show(TrendsUiState.Ready(TrendsPreviewData.view))
        compose.onNodeWithTag(TRENDS_CHART_CANVAS_TAG).performTouchInput {
            swipeLeft(
                startX = right - 1f,
                endX =
                right - 2f,
            )
        }
        compose.onNodeWithText("by 31 Jan, at this pace").assertIsDisplayed()
        compose.onNodeWithText("₹57,870").assertIsDisplayed()
    }

    @Test
    fun rangesSwitchTheChartToWeeksAndMonths() {
        show(TrendsUiState.Ready(TrendsPreviewData.view))
        compose.onNodeWithTag(rangeTag(TrendRange.THREE_MONTHS)).performClick()
        compose.onNodeWithText("Weekly spend").assertIsDisplayed()
        compose.onNodeWithText("Week of 28 Dec").assertIsDisplayed()
        compose.onNodeWithTag(rangeTag(TrendRange.YEAR)).performClick()
        compose.onNodeWithText("Monthly spend").assertIsDisplayed()
        compose.onNodeWithText("December").assertIsDisplayed()
        // Averages read in whole rupees.
        compose.onNodeWithText("December was your highest month, at ₹52,100. You average ₹46,658 a month.")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun tappingACategoryOrACellExplainsIt() {
        show(TrendsUiState.Ready(TrendsPreviewData.view))
        compose.onNodeWithText(
            "₹8,420 so far, against ₹5,930 by now in a usual month (+42%).",
        ).performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Shopping, +28%").performScrollTo().performClick()
        compose.onNodeWithText("₹6,140 so far, against ₹4,800 by now in a usual month (+28%).").assertIsDisplayed()

        // The grid opens on the busiest cell: Saturday evening.
        compose.onNodeWithText("Saturday evening (6–10 pm)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Monday late morning (10 am–2 pm): ₹420").performScrollTo().performClick()
        compose.onNodeWithText("Monday late morning (10 am–2 pm)").assertIsDisplayed()
        compose.onNodeWithText("₹420 on average, mostly eating out.").assertIsDisplayed()
    }

    @Test
    fun allTrendsOpenOneAtATime() {
        show(TrendsUiState.Ready(TrendsPreviewData.view))
        compose.onNodeWithText("Eating out is up 42% this month").performScrollTo().performClick()
        compose.onNodeWithText(
            "₹8,420 so far, against ₹5,930 by this point in a usual month.",
        ).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("A new regular payment to StreamBox").performScrollTo().performClick()
        compose.onNodeWithText(
            "₹499 on 3 Jan. Valo now counts it as a regular payment.",
        ).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("₹8,420 so far, against ₹5,930 by this point in a usual month.").assertDoesNotExist()
    }

    @Test
    fun earlyInTheMonthThePageOpensOnWeeksAndTalksAboutLastMonth() {
        val early = TrendsPreviewData.view.copy(early = true, movesPeriod = TrendsPreviewData.view.weekly.last().range)
        show(TrendsUiState.Ready(early))
        compose.onNodeWithText("Weekly spend").assertIsDisplayed()

        compose.onNodeWithTag(rangeTag(TrendRange.MONTH)).performClick()
        compose.onNodeWithText("Spending pace, January").assertIsDisplayed()
        compose.onNodeWithText("vs usual", substring = true).assertDoesNotExist()
        compose.onNodeWithText("It's early in January, so there's no projection yet. It starts on 7 Jan.")
            .performScrollTo()
            .assertIsDisplayed()

        compose.onNodeWithText("Last month, against a usual month before it").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(
            "₹8,420 last month, against ₹5,930 in a usual month (+42%).",
        ).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("₹3,860 last month").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun amountsAreMaskedInPrivacyMode() {
        show(TrendsUiState.Ready(TrendsPreviewData.view), hidden = true)
        compose.onNodeWithText("₹22,400").assertDoesNotExist()
        compose.onAllNodesWithText("₹ •••• spent so far this month", substring = true).onFirst().assertIsDisplayed()
    }

    @Test
    fun withoutHistoryThePageSaysWhatItNeeds() {
        show(TrendsUiState.NotEnoughHistory)
        compose.onNodeWithText("Trends need a month to compare with").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back", substring = true).performClick()
        assertEquals(1, backs)
    }
}

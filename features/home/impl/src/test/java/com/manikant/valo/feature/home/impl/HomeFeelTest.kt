package com.manikant.valo.feature.home.impl

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.haptics.ValoHaptics
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How Home feels (#211): a card tap ticks, a control inside a card keeps its own tap, a scroll
 * plays nothing. The rolling amounts still read as the final values.
 */
@RunWith(AndroidJUnit4::class)
class HomeFeelTest {

    @get:Rule
    val compose = createComposeRule()

    private val felt = mutableListOf<ValoHapticEvent>()
    private var coverageOpened = 0

    private fun show(state: HomeUiState) {
        compose.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalValoHaptics provides ValoHaptics { felt += it }) {
                    HomeScreen(
                        state = state,
                        onOpenCoverage = { coverageOpened++ },
                    )
                }
            }
        }
    }

    @Test
    fun tappingACardTicksOnce() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(REALLY_YOURS_TAG).performClick()

        assertEquals(listOf(ValoHapticEvent.Tick), felt)
        // The amounts rolled in again and rest on the same values.
        compose.onNodeWithText("₹84,300", useUnmergedTree = true).assertExists()
    }

    @Test
    fun theCoverageMeterKeepsItsOwnTap() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(COVERAGE_TAG).performScrollTo().performClick()

        assertEquals(1, coverageOpened)
        assertEquals("the card under the meter stays quiet", emptyList<ValoHapticEvent>(), felt)
    }

    @Test
    fun scrollingPlaysNothing() {
        show(HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet))

        compose.onNodeWithTag(REALLY_YOURS_TAG).performTouchInput { swipeUp() }

        assertEquals(emptyList<ValoHapticEvent>(), felt)
    }
}

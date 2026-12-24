package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.haptics.ValoHaptics
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The design system's #211 feel: press-and-hold reveals a hidden amount with the reveal haptic
 * (still a text swap), the privacy eye reveals or ticks, Back ticks, and an animated meter tells
 * screen readers its final value from the start.
 */
@RunWith(AndroidJUnit4::class)
class FeelTest {

    @get:Rule
    val compose = createComposeRule()

    private val felt = mutableListOf<ValoHapticEvent>()

    @Test
    fun holdingAHiddenAmountRevealsItWithTheRevealHaptic() {
        compose.setContent {
            Felt {
                AmountText(
                    text = "₹46,800",
                    spokenText = "rupees forty six thousand eight hundred",
                    maskedText = maskedAmount("₹"),
                    modifier = Modifier.testTag(AMOUNT),
                    hidden = true,
                    rolling = true,
                )
            }
        }
        compose.onNodeWithText("₹ ••••").assertExists()

        compose.onNodeWithTag(AMOUNT).performTouchInput { longClick() }

        assertEquals(listOf(ValoHapticEvent.Reveal), felt)
        // Released: hidden again, as text.
        compose.onNodeWithText("₹ ••••").assertExists()
    }

    @Test
    fun theEyeRevealsAmountsWithTheRevealHapticAndHidesThemWithATick() {
        var hidden by mutableStateOf(true)
        compose.setContent { Felt { PrivacyToggleAction(hidden = hidden, onHiddenChange = { hidden = it }) } }

        compose.onNodeWithContentDescription("Hide amounts").performClick()
        compose.onNodeWithContentDescription("Hide amounts").performClick()

        assertEquals(listOf(ValoHapticEvent.Reveal, ValoHapticEvent.Tick), felt)
        assertEquals(true, hidden)
    }

    @Test
    fun backTicks() {
        var backs = 0
        compose.setContent { Felt { ValoTopBar(title = "Coverage", onBack = { backs++ }) } }

        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(listOf(ValoHapticEvent.Tick), felt)
        assertEquals(1, backs)
    }

    @Test
    fun anAnimatedMeterReadsItsFinalValue() {
        compose.mainClock.autoAdvance = false
        compose.setContent { Felt { Meter(fraction = 0.92f, modifier = Modifier.testTag(METER), animateFill = true) } }

        compose.onNodeWithTag(METER).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.92f, 0f..1f)),
        )
    }

    @Composable
    private fun Felt(content: @Composable () -> Unit) {
        ValoTheme {
            CompositionLocalProvider(LocalValoHaptics provides ValoHaptics { felt += it }) {
                Column { content() }
            }
        }
    }

    private companion object {
        const val AMOUNT = "amount"
        const val METER = "meter"
    }
}

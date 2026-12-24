package com.manikant.valo.feature.onboarding.impl

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.haptics.ValoHaptics
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.flow.TourStep
import com.manikant.valo.feature.onboarding.impl.ui.TOUR_CARD_TAG
import com.manikant.valo.feature.onboarding.impl.ui.TOUR_SPOTLIGHT_TAG
import com.manikant.valo.feature.onboarding.impl.ui.TourOverlay
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class TourOverlayTest {

    @get:Rule
    val compose = createComposeRule()

    private val felt = mutableListOf<ValoHapticEvent>()
    private val haptics = ValoHaptics { felt += it }

    @Test
    fun theTourSpotlightsItsTargetAndStepsOnWithATick() {
        var step by mutableStateOf(TourStep.SafeToSpend)
        var closed = 0
        compose.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalValoHaptics provides haptics) {
                    TourOverlay(
                        step = step,
                        target = Rect(16f, 100f, 300f, 300f),
                        onNext = { step = TourStep.entries[step.ordinal + 1] },
                        onClose = { closed++ },
                    )
                }
            }
        }
        compose.onNodeWithTag(TOUR_SPOTLIGHT_TAG).assertExists()
        compose.onNodeWithText("Safe-to-spend").assertExists()
        compose.onNodeWithText("1 of 3").assertExists()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Owed").assertExists()
        compose.onNodeWithText("Next").performClick()
        compose.onNodeWithText("Ask Valo").assertExists()
        compose.onNodeWithText("Skip").assertDoesNotExist()
        assertEquals(listOf(ValoHapticEvent.Tick, ValoHapticEvent.Tick), felt)
        assertEquals(0, closed)
    }

    @Test
    fun gotItConfirmsAndSkipTicks() {
        var nexts = 0
        var closed = 0
        var step by mutableStateOf(TourStep.AskValo)
        compose.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalValoHaptics provides haptics) {
                    TourOverlay(step = step, target = null, onNext = { nexts++ }, onClose = { closed++ })
                }
            }
        }
        compose.onNodeWithText("Got it").performClick()
        step = TourStep.SafeToSpend
        compose.onNodeWithText("Skip").performClick()
        assertEquals(listOf(ValoHapticEvent.Confirm, ValoHapticEvent.Tick), felt)
        assertEquals(1 to 1, nexts to closed)
    }

    @Test
    fun withNoTargetOnScreenTheHintSitsUndimmed() {
        compose.setContent {
            ValoTheme { TourOverlay(step = TourStep.Owed, target = null, onNext = {}, onClose = {}) }
        }
        compose.onNodeWithTag(TOUR_CARD_TAG).assertExists()
        compose.onNodeWithTag(TOUR_SPOTLIGHT_TAG).assertDoesNotExist()
    }
}

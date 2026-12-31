package com.manikant.valo.feature.onboarding.impl

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.spotlight.LocalSpotlightTargets
import com.manikant.valo.core.designsystem.spotlight.SpotlightTargets
import com.manikant.valo.core.designsystem.spotlight.spotlightTarget
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.api.TourTarget
import com.manikant.valo.feature.onboarding.impl.flow.TourStep
import com.manikant.valo.feature.onboarding.impl.ui.TARGET_WAIT_MILLIS
import com.manikant.valo.feature.onboarding.impl.ui.TOUR_CARD_TAG
import com.manikant.valo.feature.onboarding.impl.ui.TourHost
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** #243 QA-49: the tour only points at cards that are on screen. */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class TourHostTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun onAnEmptyHomeTheCardStepsAreSkipped() {
        var nexts = 0
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalSpotlightTargets provides SpotlightTargets()) {
                ValoTheme { TourHost(step = TourStep.SafeToSpend, onNext = { nexts++ }, onClose = {}) }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag(TOUR_CARD_TAG).assertDoesNotExist()
        compose.mainClock.advanceTimeBy(TARGET_WAIT_MILLIS + 100)
        assertEquals(1, nexts)
    }

    @Test
    fun aCardOnScreenGetsItsHint() {
        var nexts = 0
        compose.setContent {
            CompositionLocalProvider(LocalSpotlightTargets provides SpotlightTargets()) {
                ValoTheme {
                    Box {
                        Column {
                            Box(Modifier.fillMaxWidth().height(120.dp).spotlightTarget(TourTarget.SafeToSpend))
                        }
                        TourHost(step = TourStep.SafeToSpend, onNext = { nexts++ }, onClose = {})
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(TARGET_WAIT_MILLIS + 100)
        compose.onNodeWithTag(TOUR_CARD_TAG).assertExists()
        assertEquals(0, nexts)
    }

    @Test
    fun theValoButtonStepAlwaysShows() {
        compose.setContent {
            CompositionLocalProvider(LocalSpotlightTargets provides SpotlightTargets()) {
                ValoTheme { TourHost(step = TourStep.AskValo, onNext = {}, onClose = {}) }
            }
        }
        compose.onNodeWithTag(TOUR_CARD_TAG).assertExists()
    }
}

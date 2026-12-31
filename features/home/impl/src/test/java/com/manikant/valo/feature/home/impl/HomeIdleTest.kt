package com.manikant.valo.feature.home.impl

import androidx.compose.runtime.Recomposer
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Home with nothing changing draws nothing (#243 QA-17): once its entrance has played, no
 * animation clock is left waiting for a frame. On the phone Home redrew at about 120 frames a
 * second while idle, and the glass bars blurred again for every one of them.
 */
@RunWith(AndroidJUnit4::class)
class HomeIdleTest {

    @get:Rule
    val compose = createComposeRule()

    /** Frames in [millis] at which some animation still waited for the next frame. */
    private fun busyFrames(millis: Long): Int {
        var busy = 0
        repeat((millis / FRAME_MILLIS).toInt()) {
            compose.mainClock.advanceTimeBy(FRAME_MILLIS)
            if (Recomposer.runningRecomposers.value.any { it.hasPendingWork }) busy++
        }
        return busy
    }

    @Test
    fun homeSettlesToNoFramesOnceItsEntranceHasPlayed() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ValoTheme {
                HomeScreen(
                    state = HomeUiState.Ready(HomePreviewData.snapshot, SafeToSpend.NotAvailableYet),
                    theme = ThemePreference.System,
                    onThemeSelected = {},
                    onOpenCoverage = {},
                )
            }
        }
        assertTrue("the entrance animates", busyFrames(ENTRANCE_MILLIS) > 0)

        assertEquals("frames asked for while idle", 0, busyFrames(IDLE_MILLIS))
    }

    private companion object {
        const val FRAME_MILLIS = 16L

        /** Long enough for every entrance: rise-ins, bars, rolling amounts and Valo's hello. */
        const val ENTRANCE_MILLIS = 10_000L
        const val IDLE_MILLIS = 10_000L
    }
}

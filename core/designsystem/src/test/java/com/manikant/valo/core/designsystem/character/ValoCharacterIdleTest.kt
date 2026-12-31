package com.manikant.valo.core.designsystem.character

import androidx.compose.runtime.Recomposer
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Valo's loops stop when nothing is going on (#243 QA-17): a calm mood plays for a few seconds,
 * then asks for no more frames. A mood that shows work going on keeps moving while it is shown.
 */
@RunWith(AndroidJUnit4::class)
class ValoCharacterIdleTest {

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

    private fun show(moods: List<ValoMood>) {
        compose.mainClock.autoAdvance = false
        compose.setContent { ValoTheme { moods.forEach { ValoCharacter(it) } } }
    }

    @Test
    fun `calm moods play for a while, then rest`() {
        val calm = ValoMood.entries - listOf(ValoMood.Listening, ValoMood.Thinking, ValoMood.Speaking)
        show(calm)
        assertTrue("they move at first", busyFrames(SETTLE_MILLIS) > 0)

        assertEquals("frames asked for once settled", 0, busyFrames(IDLE_MILLIS))
    }

    @Test
    fun `thinking keeps moving while it is shown`() {
        show(listOf(ValoMood.Thinking))
        busyFrames(SETTLE_MILLIS)

        val frames = (IDLE_MILLIS / FRAME_MILLIS).toInt()
        assertEquals("every frame", frames, busyFrames(IDLE_MILLIS))
    }

    private companion object {
        const val FRAME_MILLIS = 16L

        /** Past the settle time and the longest loop that started inside it. */
        const val SETTLE_MILLIS = 10_000L
        const val IDLE_MILLIS = 5_000L
    }
}

package com.manikant.valo.core.designsystem.motion

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.designsystem.theme.LocalValoMotion
import com.manikant.valo.core.designsystem.theme.ValoMotion
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The roll draws frames that are neither value, and rests on exactly the new text, as a plain
 * render of it would. Under reduced motion every frame is one value or the other.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h200dp-hdpi")
class RollingTextTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun rollsBetweenValuesAndRestsOnTheNewText() {
        var text by mutableStateOf(OLD)
        compose.setContent { Content(text, reduceMotion = false) }
        compose.mainClock.autoAdvance = false
        text = NEW
        // Apply the change, then step: the animation takes its start time from its first frame.
        compose.waitForIdle()
        repeat(HALF_ROLL_STEPS) {
            compose.mainClock.advanceTimeBy(STEP_MILLIS)
            compose.waitForIdle()
        }
        val middle = capture()
        compose.mainClock.advanceTimeBy(FULL_ROLL_MILLIS)
        compose.onNodeWithTag(TAG).assertTextEquals(NEW)

        assertFalse("mid-roll is not the old value", middle.samePixels(reference(OLD_TAG)))
        assertFalse("mid-roll is not the new value", middle.samePixels(reference(NEW_TAG)))
        assertTrue("rests on the new text", capture().samePixels(reference(NEW_TAG)))
    }

    @Test
    fun rollInStartsFromZeroAndRestsOnTheText() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            ValoTheme {
                CompositionLocalProvider(LocalValoMotion provides ValoMotion(reduceMotion = false)) {
                    Column {
                        RollingText(NEW, modifier = Modifier.testTag(TAG), rollIn = true)
                        RollingText(NEW, modifier = Modifier.testTag(NEW_TAG))
                    }
                }
            }
        }
        compose.waitForIdle()
        repeat(HALF_ROLL_STEPS) {
            compose.mainClock.advanceTimeBy(STEP_MILLIS)
            compose.waitForIdle()
        }
        assertFalse("mid-roll-in is not the value yet", capture().samePixels(reference(NEW_TAG)))
        compose.onNodeWithTag(TAG).assertTextEquals(NEW)

        compose.mainClock.advanceTimeBy(FULL_ROLL_MILLIS)
        assertTrue("rests on the text", capture().samePixels(reference(NEW_TAG)))
    }

    @Test
    fun zeroedKeepsEverythingButTheDigits() {
        assertEquals("₹0,00,000", zeroed("₹1,21,840"))
        assertEquals("00% accounted for", zeroed("92% accounted for"))
    }

    @Test
    fun reducedMotionJumps() {
        var text by mutableStateOf(OLD)
        compose.setContent { Content(text, reduceMotion = true) }
        compose.mainClock.autoAdvance = false
        text = NEW
        repeat(FRAMES_TO_CHECK) {
            compose.mainClock.advanceTimeByFrame()
            val frame = capture()
            assertTrue(
                "frame $it shows one value, not a roll",
                frame.samePixels(reference(OLD_TAG)) || frame.samePixels(reference(NEW_TAG)),
            )
        }
        compose.mainClock.advanceTimeBy(FULL_ROLL_MILLIS)
        assertTrue(capture().samePixels(reference(NEW_TAG)))
    }

    @Composable
    private fun Content(text: String, reduceMotion: Boolean) {
        ValoTheme {
            CompositionLocalProvider(LocalValoMotion provides ValoMotion(reduceMotion = reduceMotion)) {
                Column {
                    RollingText(text, modifier = Modifier.testTag(TAG))
                    RollingText(OLD, modifier = Modifier.testTag(OLD_TAG))
                    RollingText(NEW, modifier = Modifier.testTag(NEW_TAG))
                }
            }
        }
    }

    private fun reference(tag: String): ImageBitmap = compose.onNodeWithTag(tag).captureToImage()

    private fun capture(): ImageBitmap = compose.onNodeWithTag(TAG).captureToImage()

    private fun ImageBitmap.samePixels(other: ImageBitmap): Boolean {
        if (width != other.width || height != other.height) return false
        val a = IntArray(width * height).also { readPixels(it) }
        val b = IntArray(width * height).also { other.readPixels(it) }
        return a.contentEquals(b)
    }

    private companion object {
        const val OLD = "₹1,240"
        const val NEW = "₹1,290"
        const val TAG = "rolling"
        const val OLD_TAG = "old"
        const val NEW_TAG = "new"
        const val HALF_ROLL_STEPS = 5
        const val STEP_MILLIS = 64L
        const val FULL_ROLL_MILLIS = 1_000L
        const val FRAMES_TO_CHECK = 20
    }
}

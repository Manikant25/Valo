package com.manikant.valo.core.designsystem.haptics

import android.view.HapticFeedbackConstants.CLOCK_TICK
import android.view.HapticFeedbackConstants.CONFIRM
import android.view.HapticFeedbackConstants.CONTEXT_CLICK
import android.view.HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE
import android.view.HapticFeedbackConstants.LONG_PRESS
import android.view.HapticFeedbackConstants.REJECT
import android.view.HapticFeedbackConstants.SEGMENT_TICK
import android.view.HapticFeedbackConstants.VIRTUAL_KEY
import org.junit.Assert.assertEquals
import org.junit.Test

/** Each semantic event maps to the best constant the API level has, and older phones fall back. */
class ValoHapticsTest {

    @Test
    fun android10UsesTheOldConstants() {
        assertMapping(
            sdkInt = 29,
            ValoHapticEvent.Tick to CLOCK_TICK,
            ValoHapticEvent.Confirm to VIRTUAL_KEY,
            ValoHapticEvent.Success to VIRTUAL_KEY,
            ValoHapticEvent.Reject to LONG_PRESS,
            ValoHapticEvent.Reveal to LONG_PRESS,
            ValoHapticEvent.Threshold to CONTEXT_CLICK,
        )
    }

    @Test
    fun android11To13GetConfirmAndReject() {
        for (sdk in 30..33) {
            assertMapping(
                sdkInt = sdk,
                ValoHapticEvent.Tick to CLOCK_TICK,
                ValoHapticEvent.Confirm to CONFIRM,
                ValoHapticEvent.Success to CONFIRM,
                ValoHapticEvent.Reject to REJECT,
                ValoHapticEvent.Reveal to LONG_PRESS,
                ValoHapticEvent.Threshold to CONTEXT_CLICK,
            )
        }
    }

    @Test
    fun android14GetsSegmentTickAndThreshold() {
        for (sdk in listOf(34, 35, 36, 37)) {
            assertMapping(
                sdkInt = sdk,
                ValoHapticEvent.Tick to SEGMENT_TICK,
                ValoHapticEvent.Confirm to CONFIRM,
                ValoHapticEvent.Success to CONFIRM,
                ValoHapticEvent.Reject to REJECT,
                ValoHapticEvent.Reveal to LONG_PRESS,
                ValoHapticEvent.Threshold to GESTURE_THRESHOLD_ACTIVATE,
            )
        }
    }

    @Test
    fun everyEventIsMapped() {
        assertEquals(ValoHapticEvent.entries.size, ValoHapticEvent.entries.map { hapticFeedbackConstant(it, 37) }.size)
    }

    @Test
    fun noOpFeelsNothing() {
        ValoHapticEvent.entries.forEach(NoOpValoHaptics::perform)
    }

    private fun assertMapping(sdkInt: Int, vararg expected: Pair<ValoHapticEvent, Int>) {
        assertEquals(ValoHapticEvent.entries.toSet(), expected.map { it.first }.toSet())
        for ((event, constant) in expected) {
            assertEquals("$event on API $sdkInt", constant, hapticFeedbackConstant(event, sdkInt))
        }
    }
}

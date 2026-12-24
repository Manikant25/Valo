package com.manikant.valo.core.designsystem.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class ValoVisualTierTest {
    private val roomy = VisualTierInputs(
        sdkInt = 35,
        isLowRamDevice = false,
        totalMemoryBytes = 8L * GIB,
        powerSave = false,
        reduceMotion = false,
    )

    @Test
    fun modernRoomyPhoneGetsFull() {
        assertEquals(ValoVisualTier.Full, valoVisualTier(roomy))
        assertEquals(ValoVisualTier.Full, valoVisualTier(roomy.copy(sdkInt = 33)))
    }

    @Test
    fun android12GetsReduced() {
        assertEquals(ValoVisualTier.Reduced, valoVisualTier(roomy.copy(sdkInt = 31)))
        assertEquals(ValoVisualTier.Reduced, valoVisualTier(roomy.copy(sdkInt = 32)))
    }

    @Test
    fun lowMemoryGetsReduced() {
        assertEquals(ValoVisualTier.Reduced, valoVisualTier(roomy.copy(isLowRamDevice = true)))
        // A "4 GB" phone reports a little under 4 GiB.
        assertEquals(ValoVisualTier.Reduced, valoVisualTier(roomy.copy(totalMemoryBytes = 3_700_000_000L)))
        assertEquals(ValoVisualTier.Reduced, valoVisualTier(roomy.copy(totalMemoryBytes = 4L * GIB)))
        // A "6 GB" phone reports well over it.
        assertEquals(ValoVisualTier.Full, valoVisualTier(roomy.copy(totalMemoryBytes = 5_600_000_000L)))
    }

    @Test
    fun unknownMemoryDoesNotCountAsLow() {
        assertEquals(ValoVisualTier.Full, valoVisualTier(roomy.copy(totalMemoryBytes = 0L)))
    }

    @Test
    fun batterySaverGetsReduced() {
        assertEquals(ValoVisualTier.Reduced, valoVisualTier(roomy.copy(powerSave = true)))
    }

    @Test
    fun android11AndOlderGetBasic() {
        assertEquals(ValoVisualTier.Basic, valoVisualTier(roomy.copy(sdkInt = 30)))
        assertEquals(ValoVisualTier.Basic, valoVisualTier(roomy.copy(sdkInt = 29)))
    }

    @Test
    fun reducedMotionGetsBasicEverywhere() {
        assertEquals(ValoVisualTier.Basic, valoVisualTier(roomy.copy(reduceMotion = true)))
        assertEquals(
            ValoVisualTier.Basic,
            valoVisualTier(roomy.copy(sdkInt = 31, isLowRamDevice = true, reduceMotion = true)),
        )
    }

    @Test
    fun strongestLimitWins() {
        assertEquals(
            ValoVisualTier.Basic,
            valoVisualTier(roomy.copy(sdkInt = 30, powerSave = true, isLowRamDevice = true)),
        )
    }

    private companion object {
        const val GIB = 1024L * 1024 * 1024
    }
}

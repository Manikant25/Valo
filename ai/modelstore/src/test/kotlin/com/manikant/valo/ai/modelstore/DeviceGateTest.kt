package com.manikant.valo.ai.modelstore

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceGateTest {

    private val model = ModelCatalog.GEMMA_4_E2B.copy(memory = MemoryTiers(minGb = 6, recommendedGb = 8))

    @Test
    fun a12GbPhoneThatReportsAbout11GbTotalIsA12GbPhone() {
        // The Fold4 class: 12 GB sold, ~11 GB visible to the kernel.
        assertEquals(12, DeviceGate.nominalGb(DeviceMemory(totalBytes = 11L * GIB)))
        assertEquals(12, DeviceGate.nominalGb(DeviceMemory(totalBytes = 11_400_000_000)))
        assertEquals(DeviceTier.Supported, DeviceGate.tier(model, DeviceMemory(totalBytes = 11L * GIB)))
    }

    @Test
    fun advertisedMemoryWinsOverTotalMemory() {
        val memory = DeviceMemory(totalBytes = 7L * GIB, advertisedBytes = 12L * GIB)
        assertEquals(12, DeviceGate.nominalGb(memory))
    }

    @Test
    fun advertisedMemoryInDecimalGigabytesRoundsToTheSameSize() {
        assertEquals(12, DeviceGate.nominalGb(DeviceMemory(totalBytes = 0, advertisedBytes = 12_000_000_000)))
        assertEquals(8, DeviceGate.nominalGb(DeviceMemory(totalBytes = 0, advertisedBytes = 8_000_000_000)))
    }

    @Test
    fun aMissingOrZeroAdvertisedMemoryFallsBackToTotal() {
        assertEquals(8, DeviceGate.nominalGb(DeviceMemory(totalBytes = 7_300_000_000, advertisedBytes = 0)))
        assertEquals(8, DeviceGate.nominalGb(DeviceMemory(totalBytes = 7_300_000_000, advertisedBytes = null)))
    }

    @Test
    fun anExactSizeIsNotMovedUp() {
        assertEquals(8, DeviceGate.nominalGb(DeviceMemory(totalBytes = 8L * GIB)))
        assertEquals(12, DeviceGate.nominalGb(DeviceMemory(totalBytes = 12L * GIB + 1024)))
    }

    @Test
    fun tiersFollowTheModelsMemoryNeeds() {
        assertEquals(DeviceTier.Supported, tierFor(totalGib = 15.0)) // 16 GB
        assertEquals(DeviceTier.Supported, tierFor(totalGib = 7.4)) // 8 GB
        assertEquals(DeviceTier.Warn, tierFor(totalGib = 5.5)) // 6 GB
        assertEquals(DeviceTier.Unsupported, tierFor(totalGib = 3.6)) // 4 GB: the lite floor
        assertEquals(DeviceTier.Unsupported, tierFor(totalGib = 2.8)) // 3 GB
    }

    @Test
    fun aPhoneBeyondTheListKeepsItsOwnSize() {
        assertEquals(48, DeviceGate.nominalGb(DeviceMemory(totalBytes = 48L * GIB)))
    }

    private fun tierFor(totalGib: Double) = DeviceGate.tier(model, DeviceMemory(totalBytes = (totalGib * GIB).toLong()))

    private companion object {
        const val GIB = 1024L * 1024 * 1024
    }
}

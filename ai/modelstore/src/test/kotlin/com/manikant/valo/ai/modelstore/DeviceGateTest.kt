package com.manikant.valo.ai.modelstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceGateTest {

    private val model = ModelCatalog.GEMMA_4_E2B.copy(memory = MemoryTiers(minGb = 6, recommendedGb = 8))

    @Test
    fun a12GbPhoneThatReportsAbout11GbTotalIsA12GbPhone() {
        // The Fold4 class: 12 GB sold, ~11 GB visible to the kernel.
        assertEquals(12, DeviceGate.nominalGb(DeviceMemory(totalBytes = 11L * GIB)))
        assertEquals(12, DeviceGate.nominalGb(DeviceMemory(totalBytes = 11_400_000_000)))
        assertEquals(DeviceTier.Supported, DeviceGate.tier(model, DeviceMemory(totalBytes = 11L * GIB), ARM64))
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
    fun aPhoneWithoutA64BitRuntimeAbiIsLiteWhateverItsMemory() {
        // #183: the APK has no 32-bit LiteRT-LM runtime. A 32-bit-only phone, or the app running as a
        // 32-bit process, reports no 64-bit ABI.
        val big = DeviceMemory(totalBytes = 15L * GIB)
        assertEquals(DeviceTier.Unsupported, DeviceGate.tier(model, big, abis = emptyList()))
        assertFalse(DeviceGate.hasRuntime(emptyList()))
        assertFalse(DeviceGate.hasRuntime(listOf("armeabi-v7a", "armeabi", "x86")))
    }

    @Test
    fun the64BitAbisTheRuntimeShipsForPassTheGate() {
        assertTrue(DeviceGate.hasRuntime(ARM64))
        assertTrue(DeviceGate.hasRuntime(listOf("x86_64"))) // the emulator
        val big = DeviceMemory(totalBytes = 15L * GIB)
        assertEquals(DeviceTier.Supported, DeviceGate.tier(model, big, listOf("x86_64", "arm64-v8a")))
        // A 64-bit ABI the runtime has no build for doesn't count.
        assertEquals(DeviceTier.Unsupported, DeviceGate.tier(model, big, listOf("riscv64")))
    }

    @Test
    fun aPhoneBeyondTheListKeepsItsOwnSize() {
        assertEquals(48, DeviceGate.nominalGb(DeviceMemory(totalBytes = 48L * GIB)))
    }

    private fun tierFor(totalGib: Double) =
        DeviceGate.tier(model, DeviceMemory(totalBytes = (totalGib * GIB).toLong()), ARM64)

    private companion object {
        const val GIB = 1024L * 1024 * 1024
        val ARM64 = listOf("arm64-v8a")
    }
}

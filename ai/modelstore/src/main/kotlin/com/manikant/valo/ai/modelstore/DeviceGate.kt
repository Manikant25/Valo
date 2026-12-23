package com.manikant.valo.ai.modelstore

/**
 * What a phone says about its memory (`ActivityManager.MemoryInfo`).
 *
 * @property totalBytes `totalMem`: what the kernel can use, about 1 GB less than the phone is sold
 *   with (a 12 GB phone reports about 11 GB).
 * @property advertisedBytes `advertisedMem` (API 34+): the size the phone is sold with; null when
 *   the phone is older or reports none.
 */
data class DeviceMemory(val totalBytes: Long, val advertisedBytes: Long? = null)

/** Whether a phone can run a catalogue model. */
enum class DeviceTier {
    /** Enough memory: Valo's brain is offered. */
    Supported,

    /** Offered with a warning: it may be slow, or be closed by the system for memory. */
    Warn,

    /** Too little memory: lite mode, and the download isn't offered. */
    Unsupported,
}

/**
 * The device gate (#46): memory against a model's [MemoryTiers]. Phones are sold in a few sizes,
 * so the reported bytes are rounded up to the nearest of [NOMINAL_SIZES_GB]: an 11 GB `totalMem`
 * is a 12 GB phone, which a plain `totalMem` threshold would wrongly reject. `advertisedMem` is used
 * when the phone gives it, and goes through the same rounding (vendors report it in GB or GiB).
 */
object DeviceGate {

    /** Memory sizes phones are sold with, in GB. */
    val NOMINAL_SIZES_GB = listOf(1, 2, 3, 4, 6, 8, 10, 12, 16, 18, 20, 24, 32)

    private const val GIB = 1024.0 * 1024 * 1024

    /** A rounding margin, so a phone that reports a hair over a size (12.01 GiB) isn't moved up. */
    private const val SLACK_GB = 0.05

    /** The phone's memory as sold, in GB. */
    fun nominalGb(memory: DeviceMemory): Int {
        val bytes = memory.advertisedBytes?.takeIf { it > 0 } ?: memory.totalBytes
        val gb = bytes / GIB
        return NOMINAL_SIZES_GB.firstOrNull { gb <= it + SLACK_GB } ?: gb.toInt()
    }

    fun tier(model: CatalogModel, memory: DeviceMemory): DeviceTier {
        val gb = nominalGb(memory)
        return when {
            gb >= model.memory.recommendedGb -> DeviceTier.Supported
            gb >= model.memory.minGb -> DeviceTier.Warn
            else -> DeviceTier.Unsupported
        }
    }
}

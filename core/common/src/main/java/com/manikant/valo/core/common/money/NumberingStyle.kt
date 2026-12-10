package com.manikant.valo.core.common.money

/**
 * How digits are grouped, abbreviated and read out, independent of the currency: an Indian
 * user may see dollars in lakhs, and anyone else rupees in millions. The app picks the style
 * (stored setting, else the device region); this module never reads a platform locale.
 */
enum class NumberingStyle(
    /** Digits per group left of the last three: 2 gives 1,50,000; 3 gives 150,000. */
    internal val leadingGroupSize: Int,
    /** Named powers of ten in ascending order. The last one nests: "one lakh crore". */
    internal val scales: List<Scale>,
) {
    /** ₹1,50,000 · compact ₹1.5L, ₹2.3Cr · "rupees one lakh fifty thousand". */
    Indian(
        leadingGroupSize = 2,
        scales = listOf(
            Scale(THOUSAND, word = "thousand", compactSuffix = null),
            Scale(LAKH, word = "lakh", compactSuffix = "L"),
            Scale(CRORE, word = "crore", compactSuffix = "Cr"),
        ),
    ),

    /** ₹1,500,000 · compact ₹1.5M, ₹2.3B · "one million five hundred thousand rupees". */
    International(
        leadingGroupSize = 3,
        scales = listOf(
            Scale(THOUSAND, word = "thousand", compactSuffix = "K"),
            Scale(MILLION, word = "million", compactSuffix = "M"),
            Scale(BILLION, word = "billion", compactSuffix = "B"),
        ),
    ),
    ;

    /** Scales used by the compact format, ascending. Below the first, compact equals full. */
    internal val compactScales: List<Scale> get() = scales.filter { it.compactSuffix != null }

    /** A power of ten with a name: [size] is in major units (rupees, not paise). */
    internal class Scale(val size: ULong, val word: String, val compactSuffix: String?)
}

private const val THOUSAND = 1_000uL
private const val LAKH = 100_000uL
private const val MILLION = 1_000_000uL
private const val CRORE = 10_000_000uL
private const val BILLION = 1_000_000_000uL

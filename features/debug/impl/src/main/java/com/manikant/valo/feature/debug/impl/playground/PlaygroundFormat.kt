package com.manikant.valo.feature.debug.impl.playground

import java.util.Locale

// Numbers and values as the playground prints them.

/** 2588147712 → "2,588,147,712". */
internal fun grouped(value: Long): String = String.format(Locale.ROOT, "%,d", value)

/** Milliseconds as seconds: "3.42 s", or "850 ms" under a second. */
internal fun seconds(ms: Long): String =
    if (ms < MS_PER_SECOND) "$ms ms" else String.format(Locale.ROOT, "%.2f s", ms / MS_PER_SECOND.toDouble())

/** The value with ✓ or ✗ against the truth, when there is one to check against. */
internal fun mark(value: String?, truth: String?, check: Boolean): String {
    val text = value.orDash()
    if (!check) return text
    return if (value == truth) "$text ✓" else "$text ✗"
}

internal fun String?.orDash(): String = this ?: "—"

private const val MS_PER_SECOND = 1_000L

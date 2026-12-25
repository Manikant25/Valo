package com.manikant.valo.core.designsystem.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/**
 * Which rows of a lazy list have already risen in ([riseIn]). A lazy list composes a row again
 * when it scrolls back into view, and a row must never rise twice: motion belongs to arriving
 * content, not to scrolling. Remember one per list with [rememberRiseInOnce] and ask
 * [firstTime] with each row's key.
 */
@Stable
class RiseInOnce internal constructor() {
    private val seen = mutableSetOf<Any>()

    /** True the first time [key] asks, false ever after. */
    internal fun first(key: Any): Boolean = seen.add(key)
}

/** A [RiseInOnce] for one list, kept while the list is. */
@Composable
fun rememberRiseInOnce(): RiseInOnce = remember { RiseInOnce() }

/**
 * True only the first time the row [key] is composed: give it [riseIn] then (`riseInIf`). When
 * it scrolls back into view this is false and the row is simply there.
 */
@Composable
fun RiseInOnce.firstTime(key: Any): Boolean = remember(this, key) { first(key) }

/**
 * [riseIn] when [rise] (a [RiseInOnce.firstTime] answer), else nothing. [index] staggers rows
 * arriving together; it is capped so a long list doesn't keep its last rows waiting.
 */
fun Modifier.riseInIf(rise: Boolean, index: Int = 0): Modifier =
    if (rise) riseIn(index.coerceAtMost(MAX_STAGGERED)) else this

/** Rows past this many rise with the last one: about half a second of stagger at most. */
private const val MAX_STAGGERED = 8

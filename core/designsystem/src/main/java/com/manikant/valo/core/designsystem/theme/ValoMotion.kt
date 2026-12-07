package com.manikant.valo.core.designsystem.theme

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf

/** Motion tokens (APP_SPEC §10.6). Read through `ValoTheme.motion`. */
@Immutable
data class ValoMotion(
    /** Press states, chips, toggles. */
    val fastMillis: Int = 150,
    /** Cards expanding, sheets. */
    val mediumMillis: Int = 250,
    /** Screen transitions, splash exit. */
    val slowMillis: Int = 400,
    val standardEasing: Easing = FastOutSlowInEasing,
    val emphasizedDecelerateEasing: Easing = LinearOutSlowInEasing,
    /** Valo's hop and curl. */
    val springGentleDamping: Float = 0.8f,
    val springGentleStiffness: Float = 300f,
    /** Valo idle breathing loop. */
    val characterBreathMillis: Int = 1_800,
    /** Valo blinks at a random interval in this range. */
    val characterBlinkMinMillis: Int = 3_000,
    val characterBlinkMaxMillis: Int = 6_000,
    /**
     * True when system animations are off. Character loops stop (still poses) and
     * transitions become [fastMillis] fades.
     */
    val reduceMotion: Boolean = false,
)

val LocalValoMotion = staticCompositionLocalOf { ValoMotion() }

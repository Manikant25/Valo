package com.manikant.valo.core.designsystem.theme

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
    /** Presses, toggles, small state changes: settles fast with no visible overshoot. */
    val springSnappyDamping: Float = 0.85f,
    val springSnappyStiffness: Float = 400f,
    /** Valo's hop and curl, content rising in. */
    val springGentleDamping: Float = 0.8f,
    val springGentleStiffness: Float = 300f,
    /** Celebrations only (a goal reached): a visible bounce. */
    val springBouncyDamping: Float = 0.45f,
    val springBouncyStiffness: Float = 300f,
    /** Delay between neighbouring items of a list or column as they rise in. */
    val staggerMillis: Int = 60,
    /** How far content travels as it rises in. */
    val riseInDistance: Dp = 16.dp,
    /** Valo idle breathing loop. */
    val characterBreathMillis: Int = 1_800,
    /** Valo blinks at a random interval in this range. */
    val characterBlinkMinMillis: Int = 3_000,
    val characterBlinkMaxMillis: Int = 6_000,
    /**
     * How long Valo's loops play after a calm mood appears or changes, before it rests on a still
     * frame, so a screen with nothing changing draws nothing (#243 QA-17).
     */
    val characterSettleMillis: Int = 6_000,
    /**
     * True when system animations are off. Character loops stop (still poses), content appears
     * in place, numbers jump to their value, and transitions become [fastMillis] fades.
     */
    val reduceMotion: Boolean = false,
) {
    fun <T> snappySpring(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(springSnappyDamping, springSnappyStiffness, visibilityThreshold)

    fun <T> gentleSpring(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(springGentleDamping, springGentleStiffness, visibilityThreshold)

    fun <T> bouncySpring(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(springBouncyDamping, springBouncyStiffness, visibilityThreshold)
}

val LocalValoMotion = staticCompositionLocalOf { ValoMotion() }

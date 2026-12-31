package com.manikant.valo.core.designsystem.character

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoColors
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * Valo the coin (APP_SPEC §1): a gold coin with a face, small hands and feet, drawn with `Canvas`
 * and `Path` so it stays crisp at any size and switches colours with the theme. The [mood] sets the
 * pose and its animation; with system animations off (`ValoTheme.motion.reduceMotion`) each mood
 * shows a still pose.
 *
 * The rim is the money map: [channelShares] gives each payment channel's share of this cycle's
 * spending, in the order card, instant transfer, debit, wallet, BNPL, cash, and the rim shows them
 * as a ring of the channels' colours, from the top, clockwise. Empty draws a plain gold rim.
 *
 * Without [limbs] (#211's empty states, where Valo rests on a disc) it is the coin alone: no
 * hands, feet or ground shadow; the face, the breathing and the blink stay.
 *
 * [unlock] (read while drawing, so it can animate without recomposing) opens the [ValoMood.Locked]
 * pose: 0 holds the padlock, 1 has it gone, eyes open (see [ValoPose.unlocking]).
 *
 * Decorative unless [contentDescription] is given.
 */
@Composable
fun ValoCharacter(
    mood: ValoMood,
    modifier: Modifier = Modifier,
    size: Dp = ValoCharacterSize.Companion,
    channelShares: List<Float> = emptyList(),
    contentDescription: String? = null,
    limbs: Boolean = true,
    unlock: (() -> Float)? = null,
) {
    val motion = ValoTheme.motion
    val reduceMotion = motion.reduceMotion
    val colors = ValoTheme.colors
    val clock = rememberValoClock(mood, reduceMotion)
    val rowColors = channelColors(colors.channel)
    val described = if (contentDescription == null) {
        modifier
    } else {
        modifier.semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        }
    }
    Canvas(described.size(size)) {
        val pose = ValoPose.of(mood, clock(), reduceMotion).unlocking(unlock?.invoke() ?: 0f)
        scale(this.size.minDimension / GRID, pivot = Offset.Zero) {
            drawValo(pose, colors.character, rowColors, channelShares, limbs)
        }
    }
}

/**
 * The clock for [mood]: loops and blinks while animations are on, the still clock otherwise.
 *
 * A mood that shows work going on ([loopsWhileShown]: listening, thinking, speaking) loops for as
 * long as it is shown. Any other plays its loops for about `ValoTheme.motion.characterSettleMillis`
 * after it appears or changes, then rests on its loops' first frame (#243 QA-17): an endless
 * breath on Home redrew the screen, and the glass bars' blur over it, about 120 times a second
 * while nothing changed.
 */
@Composable
private fun rememberValoClock(mood: ValoMood, reduceMotion: Boolean): () -> ValoClock = when {
    reduceMotion -> STILL_CLOCK
    mood.loopsWhileShown -> rememberLoopingClock(mood)
    else -> rememberSettlingClock(mood)
}

private val STILL_CLOCK: () -> ValoClock = { ValoClock.STILL }

/** Endless loops and blinks, for a mood that shows work going on. */
@Composable
private fun rememberLoopingClock(mood: ValoMood): () -> ValoClock {
    val motion = ValoTheme.motion
    val transition = rememberInfiniteTransition(label = "valo")
    val breath = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(motion.characterBreathMillis), RepeatMode.Reverse),
        label = "breath",
    )
    val cycle = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(cycleMillis(mood), easing = LinearEasing)),
        label = "cycle",
    )
    val speech = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(SPEECH_MILLIS, easing = LinearEasing)),
        label = "speech",
    )
    val blink = rememberBlink(window = null)
    // Read the animated values at draw time, so the loops redraw the canvas without recomposing.
    return { ValoClock(breath.value, blink.value, cycle.value, speech.value) }
}

/**
 * The same loops for about `ValoTheme.motion.characterSettleMillis` after [mood] appears or
 * changes, each ending on its first frame, where it then rests.
 */
@Composable
private fun rememberSettlingClock(mood: ValoMood): () -> ValoClock {
    val motion = ValoTheme.motion
    val window = motion.characterSettleMillis.toLong()
    val breath = remember { Animatable(0f) }
    val cycle = remember { Animatable(0f) }
    val speech = remember { Animatable(0f) }
    LaunchedEffect(mood) {
        val breathMillis = motion.characterBreathMillis
        launch {
            repeat(loops(window, 2L * breathMillis)) {
                breath.animateTo(1f, tween(breathMillis))
                breath.animateTo(0f, tween(breathMillis))
            }
        }
        launch { cycle.loop(loops(window, cycleMillis(mood).toLong()), cycleMillis(mood)) }
        launch { speech.loop(loops(window, SPEECH_MILLIS.toLong()), SPEECH_MILLIS) }
    }
    val blink = rememberBlink(window, key = mood)
    return { ValoClock(breath.value, blink.value, cycle.value, speech.value) }
}

/** A blink every few seconds: for as long as shown without a [window], else within it. */
@Composable
private fun rememberBlink(window: Long?, key: Any? = null): Animatable<Float, AnimationVector1D> {
    val motion = ValoTheme.motion
    val blink = remember { Animatable(0f) }
    LaunchedEffect(key) {
        var elapsed = 0L
        while (true) {
            val wait = Random.nextLong(motion.characterBlinkMinMillis.toLong(), motion.characterBlinkMaxMillis.toLong())
            elapsed += wait
            if (window != null && elapsed > window) break
            delay(wait)
            blink.animateTo(1f, tween(BLINK_MILLIS))
            blink.animateTo(0f, tween(BLINK_MILLIS))
        }
    }
    return blink
}

/** Moods that show work going on: they loop for as long as they are shown. */
private val ValoMood.loopsWhileShown: Boolean
    get() = this == ValoMood.Listening || this == ValoMood.Thinking || this == ValoMood.Speaking

/** How many loops of [periodMillis] fill [windowMillis], at least one. */
private fun loops(windowMillis: Long, periodMillis: Long): Int =
    ((windowMillis + periodMillis - 1) / periodMillis).toInt().coerceAtLeast(1)

/** [times] linear sweeps 0 → 1 of [millis] each, ending back on 0, where every loop starts. */
private suspend fun Animatable<Float, AnimationVector1D>.loop(times: Int, millis: Int) {
    repeat(times) {
        snapTo(0f)
        animateTo(1f, tween(millis, easing = LinearEasing))
    }
    snapTo(0f)
}

private fun cycleMillis(mood: ValoMood): Int = when (mood) {
    ValoMood.Guarding -> GUARD_CYCLE_MILLIS
    ValoMood.Resting, ValoMood.Locked -> REST_CYCLE_MILLIS
    else -> CYCLE_MILLIS
}

private fun channelColors(channel: ValoColors.Channels): List<Color> =
    listOf(channel.card, channel.upi, channel.debit, channel.wallet, channel.bnpl, channel.cash)

@Suppress("MagicNumber") // Sample sizes and channel shares for the preview.
@ValoPreviews
@Composable
private fun ValoCharacterMoodsPreview() {
    ValoPreviewTheme {
        Column(
            Modifier.padding(ValoTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            ValoMood.entries.chunked(3).forEach { moods ->
                Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                    moods.forEach { ValoCharacter(it, size = ValoCharacterSize.Companion * 1.4f) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                ValoCharacter(ValoMood.Idle, size = ValoCharacterSize.Avatar)
                ValoCharacter(
                    ValoMood.Idle,
                    size = ValoCharacterSize.Hero,
                    channelShares = listOf(0.4f, 0.8f, 0.1f, 0.3f, 0f, 0.2f),
                )
            }
        }
    }
}

/** L-01's unlock at its start, half way and done. */
@Suppress("MagicNumber") // Sample progress.
@ValoPreviews
@Composable
private fun ValoUnlockPreview() {
    ValoPreviewTheme {
        Row(
            Modifier.padding(ValoTheme.spacing.md),
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            listOf(0f, 0.5f, 1f).forEach { progress ->
                ValoCharacter(ValoMood.Locked, size = ValoCharacterSize.Companion * 1.4f, unlock = { progress })
            }
        }
    }
}

private const val GRID = 100f
private const val BLINK_MILLIS = 80
private const val SPEECH_MILLIS = 280
private const val CYCLE_MILLIS = 1_600
private const val GUARD_CYCLE_MILLIS = 2_400
private const val REST_CYCLE_MILLIS = 3_000

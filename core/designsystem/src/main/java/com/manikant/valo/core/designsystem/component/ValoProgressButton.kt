package com.manikant.valo.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.pressScale
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import kotlinx.coroutines.delay

/**
 * The primary button for work that takes a moment (#211): [ValoButton]'s bronze pill, which shows
 * a spinner and [busyLabel] while [phase] is [ValoButtonPhase.Busy], then pops a tick beside
 * [doneLabel] on the positive fill when it turns [ValoButtonPhase.Done]. A click plays the confirm
 * haptic; turning Done after Busy plays the success haptic, once.
 *
 * While busy or done the button takes no clicks and screen readers hear it as unavailable, but it
 * keeps its colour so the label stays readable; the label is a polite live region, so the new
 * words are announced. Pick the phase from the screen's state, with [rememberValoButtonPhase] to
 * hold the tick for a moment after the work ends.
 */
@Composable
fun ValoProgressButton(
    onClick: () -> Unit,
    phase: ValoButtonPhase,
    label: String,
    modifier: Modifier = Modifier,
    busyLabel: String = label,
    doneLabel: String = label,
    enabled: Boolean = true,
) {
    val haptics = LocalValoHaptics.current
    val colors = ValoTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    var shownPhase by remember { mutableStateOf(phase) }
    LaunchedEffect(phase) {
        if (phase == ValoButtonPhase.Done && shownPhase == ValoButtonPhase.Busy) {
            haptics.perform(ValoHapticEvent.Success)
        }
        shownPhase = phase
    }
    val idle = phase == ValoButtonPhase.Idle
    val primary = ValoButtonDefaults.primaryColors()
    val buttonColors = when (phase) {
        ValoButtonPhase.Idle -> primary

        // Disabled for clicks and screen readers, but still bronze: the work is under way.
        ValoButtonPhase.Busy -> ButtonDefaults.buttonColors(
            disabledContainerColor = colors.accent.fill,
            disabledContentColor = colors.accent.onFill,
        )

        ValoButtonPhase.Done -> ButtonDefaults.buttonColors(
            disabledContainerColor = colors.status.positive,
            disabledContentColor = colors.status.onPositive,
        )
    }
    Button(
        onClick = {
            haptics.perform(ValoHapticEvent.Confirm)
            onClick()
        },
        modifier = modifier
            .pressScale(interactionSource)
            .heightIn(min = ValoButtonDefaults.PrimaryHeight),
        enabled = enabled && idle,
        shape = ValoTheme.shapes.button,
        colors = buttonColors,
        elevation = null,
        contentPadding = ValoButtonDefaults.ContentPadding,
        interactionSource = interactionSource,
    ) {
        ProvideTextStyle(ValoTheme.typography.button) { PhaseLabel(phase, label, busyLabel, doneLabel) }
    }
}

/** The label for [phase], cross-faded as it changes: the spinner or the tick beside it. */
@Composable
private fun PhaseLabel(phase: ValoButtonPhase, label: String, busyLabel: String, doneLabel: String) {
    val fadeMillis = ValoTheme.motion.fastMillis
    AnimatedContent(
        targetState = phase,
        transitionSpec = { fadeIn(tween(fadeMillis)) togetherWith fadeOut(tween(fadeMillis)) },
        contentAlignment = Alignment.Center,
        label = "progress-button",
    ) { shown ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            when (shown) {
                ValoButtonPhase.Idle -> Unit
                ValoButtonPhase.Busy -> Spinner()
                ValoButtonPhase.Done -> PoppingTick()
            }
            Text(
                text = when (shown) {
                    ValoButtonPhase.Idle -> label
                    ValoButtonPhase.Busy -> busyLabel
                    ValoButtonPhase.Done -> doneLabel
                },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/**
 * The phase for a [ValoProgressButton] whose work is [busy] and, once it ends, [succeeded]:
 * Busy while it works, Done for [DONE_HOLD_MILLIS] after it ends well, then Idle again. A success
 * that was already there when the screen opened (no work seen) stays Idle.
 */
@Composable
fun rememberValoButtonPhase(busy: Boolean, succeeded: Boolean): ValoButtonPhase {
    val wasBusy = remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    val finishedNow = succeeded && !busy && wasBusy.value
    SideEffect { wasBusy.value = busy }
    LaunchedEffect(succeeded) {
        if (!finishedNow) return@LaunchedEffect
        holding = true
        try {
            delay(DONE_HOLD_MILLIS)
        } finally {
            holding = false
        }
    }
    return when {
        busy -> ValoButtonPhase.Busy
        succeeded && (finishedNow || holding) -> ValoButtonPhase.Done
        else -> ValoButtonPhase.Idle
    }
}

/** Long enough to read "Backup saved", short enough that the button is soon ready again. */
const val DONE_HOLD_MILLIS = 2_400L

@Composable
private fun Spinner() {
    val ink = LocalContentColor.current
    CircularProgressIndicator(
        modifier = Modifier.size(SPINNER_SIZE),
        color = ink,
        trackColor = ink.copy(alpha = SPINNER_TRACK_ALPHA),
        strokeWidth = 2.dp,
    )
}

/** A tick that pops in with a small overshoot; still under reduced motion. */
@Composable
private fun PoppingTick() {
    val ink = LocalContentColor.current
    val motion = ValoTheme.motion
    val scale = remember { Animatable(if (motion.reduceMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!motion.reduceMotion) scale.animateTo(1f, motion.bouncySpring())
    }
    Canvas(
        Modifier
            .size(TICK_SIZE)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
    ) {
        // The tick from a 24-unit icon grid: M5 12.5 l4.5 4.5 L19 7.5.
        val unit = size.minDimension / TICK_GRID
        val path = Path().apply {
            moveTo(5f * unit, 12.5f * unit)
            lineTo(9.5f * unit, 17f * unit)
            lineTo(19f * unit, 7.5f * unit)
        }
        drawPath(path, ink, style = Stroke(TICK_STROKE * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private val SPINNER_SIZE = 16.dp
private const val SPINNER_TRACK_ALPHA = 0.3f
private val TICK_SIZE = 18.dp
private const val TICK_GRID = 24f
private const val TICK_STROKE = 2.6f

@ValoPreviews
@Composable
private fun ValoProgressButtonPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            ValoButtonPhase.entries.forEach { phase ->
                ValoProgressButton(
                    onClick = {},
                    phase = phase,
                    label = "Save backup file",
                    busyLabel = "Encrypting and saving…",
                    doneLabel = "Backup saved",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

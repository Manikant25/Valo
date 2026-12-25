package com.manikant.valo.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * A horizontal meter: [fraction] (0–1) of the track filled with [color]. Used for coverage and for
 * each category's share. Screen readers hear it as a progress value; put the words next to it,
 * since a meter is never the only way to read a number (APP_SPEC §10.8).
 *
 * With [animateFill], the fill grows from empty to [fraction] when the meter first shows, and
 * glides to a new fraction when it changes. The width is read in the draw phase, so a frame
 * redraws the meter without recomposing or measuring. Under reduced motion it is simply full to
 * its value. Screen readers always hear the final value.
 */
@Composable
fun Meter(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = ValoTheme.colors.accent.primary,
    trackColor: Color = ValoTheme.colors.surface.quiet,
    thickness: Dp = DEFAULT_THICKNESS,
    animateFill: Boolean = false,
) {
    val filled = fraction.coerceIn(0f, 1f)
    val track = modifier
        .fillMaxWidth()
        .height(thickness)
        .clip(ValoTheme.shapes.full)
        .background(trackColor)
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(filled, 0f..1f) }
    if (animateFill) {
        AnimatedFill(filled, color, track)
        return
    }
    Box(track) {
        if (filled > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(filled)
                    .fillMaxHeight()
                    .clip(ValoTheme.shapes.full)
                    .background(color),
            )
        }
    }
}

/** The fill drawn as a rounded bar [filled] of the width, growing from empty on first show. */
@Composable
private fun AnimatedFill(filled: Float, color: Color, track: Modifier) {
    val motion = ValoTheme.motion
    val progress = remember { Animatable(if (motion.reduceMotion) filled else 0f) }
    LaunchedEffect(filled, motion.reduceMotion) {
        if (motion.reduceMotion) {
            progress.snapTo(filled)
        } else {
            progress.animateTo(filled, tween(FILL_MILLIS, easing = motion.emphasizedDecelerateEasing))
        }
    }
    Box(
        track.drawBehind {
            val width = size.width * progress.value
            if (width > 0f) {
                drawRoundRect(color, size = Size(width, size.height), cornerRadius = CornerRadius(size.height / 2))
            }
        },
    )
}

/** Long enough to read as filling, short enough to be done before the eye moves on. */
private const val FILL_MILLIS = 900
private val DEFAULT_THICKNESS = 8.dp

@ValoPreviews
@Composable
private fun MeterPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            Meter(fraction = 0f)
            Meter(fraction = 0.42f)
            Meter(fraction = 0.92f, color = ValoTheme.colors.status.positive)
            Meter(fraction = 1f, thickness = 4.dp, color = ValoTheme.colors.brand.ink)
        }
    }
}

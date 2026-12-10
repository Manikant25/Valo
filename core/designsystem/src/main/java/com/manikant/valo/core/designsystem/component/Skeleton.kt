package com.manikant.valo.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * One placeholder block (APP_SPEC §10.7, §10.8): `surface.quiet` with a soft highlight sweeping
 * across it. With system animations off the highlight stays still. Size it like the content it
 * stands in for, and group blocks in a [SkeletonCard] or a container that sets a "Loading"
 * description, so screen readers hear one "Loading" rather than every block.
 */
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, shape: Shape = ValoTheme.shapes.sm) {
    val base = ValoTheme.colors.surface.quiet
    val fill = if (ValoTheme.motion.reduceMotion) {
        Modifier.background(base)
    } else {
        val highlight = ValoTheme.colors.border.subtle
        val sweepPx = with(LocalDensity.current) { SWEEP_WIDTH.toPx() }
        // Read in the draw phase only, so the sweep redraws the block without recomposing it.
        val progress = rememberInfiniteTransition(label = "skeleton").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = SWEEP_MILLIS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "skeleton-sweep",
        )
        Modifier.drawBehind {
            val start = -sweepPx + (size.width + 2 * sweepPx) * progress.value
            drawRect(
                Brush.linearGradient(
                    colors = listOf(base, highlight, base),
                    start = Offset(start, 0f),
                    end = Offset(start + sweepPx, size.height),
                ),
            )
        }
    }
    Box(
        modifier
            .clip(shape)
            .then(fill),
    )
}

/**
 * A placeholder shaped like a [ValoCard] with a title and [lines] lines of text. Screen readers
 * hear "Loading" once for the whole card.
 */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier, lines: Int = 2) {
    val loading = stringResource(R.string.valo_loading)
    ValoCard(modifier.clearAndSetSemantics { contentDescription = loading }) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            SkeletonBlock(
                Modifier
                    .fillMaxWidth(TITLE_WIDTH_FRACTION)
                    .height(TITLE_HEIGHT),
            )
            repeat(lines) { index ->
                val fraction = if (index == lines - 1) LAST_LINE_WIDTH_FRACTION else 1f
                SkeletonBlock(
                    Modifier
                        .fillMaxWidth(fraction)
                        .height(LINE_HEIGHT),
                )
            }
        }
    }
}

/** One slow sweep, so a loading screen reads as calm rather than busy. */
private const val SWEEP_MILLIS = 1_300
private val SWEEP_WIDTH: Dp = 160.dp
private val TITLE_HEIGHT = 20.dp
private val LINE_HEIGHT = 14.dp
private const val TITLE_WIDTH_FRACTION = 0.5f
private const val LAST_LINE_WIDTH_FRACTION = 0.7f

@ValoPreviews
@Composable
private fun SkeletonPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            SkeletonCard(Modifier.fillMaxWidth())
            SkeletonCard(Modifier.fillMaxWidth(), lines = 4)
            SkeletonBlock(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = ValoTheme.shapes.md,
            )
        }
    }
}

package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 */
@Composable
fun Meter(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = ValoTheme.colors.accent.primary,
    trackColor: Color = ValoTheme.colors.surface.quiet,
    thickness: Dp = DEFAULT_THICKNESS,
) {
    val filled = fraction.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxWidth()
            .height(thickness)
            .clip(ValoTheme.shapes.full)
            .background(trackColor)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(filled, 0f..1f) },
    ) {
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

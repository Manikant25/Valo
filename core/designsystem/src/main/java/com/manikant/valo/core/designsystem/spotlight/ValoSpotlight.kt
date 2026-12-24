package com.manikant.valo.core.designsystem.spotlight

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * A tour's spotlight: the `scrim` over everything, with a rounded hole at [hole] (in this
 * composable's own pixels) so the element underneath shows at full strength, ringed by a thin
 * bronze rim. With no [hole] the whole area is dimmed.
 *
 * Moving to a new hole glides there on the gentle spring; under reduced motion it jumps. The hole
 * is read in the draw phase only, so following a scrolling element redraws without recomposing.
 * The hole is cut with an offscreen layer and [BlendMode.DstOut], which every supported phone
 * draws in one pass.
 */
@Composable
fun ValoSpotlight(hole: Rect?, modifier: Modifier = Modifier, cornerRadius: Dp = SpotlightDefaults.CornerRadius) {
    val colors = ValoTheme.colors
    val motion = ValoTheme.motion
    val hairline = ValoTheme.spacing.hairline
    val animated = remember { Animatable(hole ?: Rect.Zero, Rect.VectorConverter) }
    var hasHole by remember { mutableStateOf(hole != null) }
    LaunchedEffect(hole, motion.reduceMotion) {
        val target = hole ?: return@LaunchedEffect
        // A first hole appears where it is; only a move between two holes glides.
        if (motion.reduceMotion ||
            !hasHole
        ) {
            animated.snapTo(target)
        } else {
            animated.animateTo(target, motion.gentleSpring())
        }
        hasHole = true
    }
    val showHole = hole != null
    Canvas(modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        drawRect(colors.scrim)
        if (!showHole) return@Canvas
        val rect = animated.value
        val corner = CornerRadius(cornerRadius.toPx())
        drawRoundRect(Color.Black, rect.topLeft, rect.size, corner, blendMode = BlendMode.DstOut)
        drawRoundRect(
            color = colors.accent.fill.copy(alpha = SpotlightDefaults.RIM_ALPHA),
            topLeft = rect.topLeft,
            size = rect.size,
            cornerRadius = corner,
            style = Stroke(hairline.toPx()),
        )
    }
}

object SpotlightDefaults {
    /** The cards' own corner (`shapes.card`), so a card's hole fits it exactly. */
    val CornerRadius: Dp = Dp(20f)

    /** The rim is the accent at half strength: a hint of bronze, not a second outline. */
    const val RIM_ALPHA: Float = 0.5f
}

@ValoPreviews
@Composable
private fun ValoSpotlightPreview() {
    ValoPreviewTheme {
        var origin by remember { mutableStateOf<Offset?>(null) }
        var target by remember { mutableStateOf<Rect?>(null) }
        Box(Modifier.onGloballyPositioned { origin = it.positionInWindow() }) {
            Column(
                modifier = Modifier.padding(ValoTheme.spacing.gutter),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
            ) {
                ValoCard(Modifier.fillMaxWidth()) { Text("Spent this month", style = ValoTheme.typography.titleMd) }
                ValoCard(
                    Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { target = it.boundsInWindow() },
                ) { Text("Safe to spend today", style = ValoTheme.typography.titleMd) }
                ValoCard(Modifier.fillMaxWidth()) { Text("Owed on cards", style = ValoTheme.typography.titleMd) }
            }
            val start = origin
            ValoSpotlight(
                hole = if (start == null) null else target?.translate(-start.x, -start.y),
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

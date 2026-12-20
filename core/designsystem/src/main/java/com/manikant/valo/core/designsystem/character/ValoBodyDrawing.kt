@file:Suppress("MagicNumber") // Coordinates and proportions in the character's 100-unit design grid.

package com.manikant.valo.core.designsystem.character

// Valo's body, tail and feet; the face is in ValoFaceDrawing.kt.

import androidx.compose.animation.core.Animatable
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
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

internal fun DrawScope.drawValo(
    pose: ValoPose,
    colors: ValoColors.CharacterColors,
    rowColors: List<Color>,
    shares: List<Float>,
) {
    translate(top = -pose.lift) {
        rotate(degrees = pose.lean, pivot = Offset(GROUND_X, GROUND_Y)) {
            scale(pose.bodyScale, pivot = Offset(GROUND_X, GROUND_Y)) {
                drawTail(pose, colors)
                drawFeet(pose, colors)
                drawBody(pose, colors, rowColors, shares)
                if (pose.curl < 1f) drawHead(pose, colors)
                if (pose.sleeping) drawSleepParticles(pose, colors)
            }
        }
    }
}

/** The body: an egg of overlapping coin-like scales, rounder as Valo curls. */
private fun bodyRect(pose: ValoPose): Rect {
    val width = lerpF(60f, 54f, pose.curl)
    val height = lerpF(46f, 52f, pose.curl)
    val center = Offset(lerpF(58f, 54f, pose.curl), lerpF(60f, 58f, pose.curl))
    return Rect(center.x - width / 2, center.y - height / 2, center.x + width / 2, center.y + height / 2)
}

private fun DrawScope.drawBody(
    pose: ValoPose,
    colors: ValoColors.CharacterColors,
    rowColors: List<Color>,
    shares: List<Float>,
) {
    val rect = bodyRect(pose)
    val outline = Path().apply { addOval(rect) }
    drawPath(outline, colors.scale)
    val rows = if (shares.isEmpty()) DEFAULT_ROWS else shares.size.coerceIn(1, rowColors.size)
    clipPath(outline) {
        // Bottom row first, so each row's edge overlaps the one below, like a pangolin's scales.
        for (row in rows - 1 downTo 0) {
            val y = rect.top + (row + 0.5f) * rect.height / rows
            val share = shares.getOrNull(row)?.coerceIn(0f, 1f) ?: 0f
            val ripple = pose.shimmer * max(0f, sin(((pose.shimmerPhase - row.toFloat() / rows) * 2 * PI).toFloat()))
            drawScaleRow(rect, y, row, share, rowColors[row % rowColors.size], ripple, colors)
        }
    }
    drawPath(outline, colors.scaleShade, style = Stroke(width = 1.6f))
    if (pose.glint > 0f) drawSparkle(Offset(rect.left + rect.width * 0.62f, rect.top + 9f), 4f * pose.glint, colors)
}

private fun DrawScope.drawScaleRow(
    body: Rect,
    y: Float,
    row: Int,
    share: Float,
    channel: Color,
    ripple: Float,
    colors: ValoColors.CharacterColors,
) {
    val radius = 6f
    val offset = if (row % 2 == 0) 0f else radius
    val xs = generateSequence(body.left - radius + offset) {
        it + radius * 2
    }.takeWhile { it < body.right + radius }.toList()
    val tinted = (xs.size * share).toInt()
    xs.forEachIndexed { index, x ->
        // Rows fill from the tail end: the head covers the front of the body.
        val base = if (index >= xs.size - tinted) lerp(colors.scale, channel, CHANNEL_TINT) else colors.scale
        val fill = lerp(base, colors.eyeHighlight, ripple * SHIMMER_LIGHTEN)
        drawCircle(fill, radius, Offset(x, y))
        drawArc(
            color = colors.scaleShade,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(x - radius, y - radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(width = 1.2f),
        )
    }
}

private fun DrawScope.drawTail(pose: ValoPose, colors: ValoColors.CharacterColors) {
    val curl = max(pose.tailCurl, pose.curl)
    val tip = Offset(lerpF(90f, 76f, curl), lerpF(88f, 80f, curl))
    val tail = Path().apply {
        moveTo(80f, 66f)
        quadraticTo(lerpF(98f, 90f, curl), 70f, lerpF(96f, 88f, curl), 82f)
        quadraticTo(lerpF(94f, 86f, curl), 92f, tip.x, tip.y)
    }
    drawPath(tail, colors.scale, style = Stroke(width = 9f, cap = StrokeCap.Round))
    drawPath(tail, colors.scaleShade, style = Stroke(width = 1.4f, cap = StrokeCap.Round))
    if (pose.lock) drawLock(tip, pose.lockGlint, colors)
}

/** The small lock on the tail tip (Proud: offline, nothing leaves the phone). */
private fun DrawScope.drawLock(at: Offset, glint: Float, colors: ValoColors.CharacterColors) {
    val body = Rect(at.x - 3.5f, at.y - 1f, at.x + 3.5f, at.y + 5f)
    drawArc(
        color = colors.scaleShade,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(at.x - 2.4f, at.y - 4.4f),
        size = Size(4.8f, 6.8f),
        style = Stroke(width = 1.4f),
    )
    drawRoundRect(colors.scaleShade, body.topLeft, body.size, CornerRadius(1.2f, 1.2f))
    if (glint > 0f) drawSparkle(Offset(at.x + 4f, at.y - 4f), 3f * glint, colors)
}

private fun DrawScope.drawFeet(pose: ValoPose, colors: ValoColors.CharacterColors) {
    if (pose.curl >= 1f) return
    listOf(44f, 70f).forEach { x ->
        drawOval(colors.scaleShade, topLeft = Offset(x - 5f, 80f), size = Size(10f, 6f))
    }
}

internal fun lerpF(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

private const val GROUND_X = 56f
private const val GROUND_Y = 86f
private const val DEFAULT_ROWS = 5
private const val CHANNEL_TINT = 0.75f
private const val SHIMMER_LIGHTEN = 0.3f

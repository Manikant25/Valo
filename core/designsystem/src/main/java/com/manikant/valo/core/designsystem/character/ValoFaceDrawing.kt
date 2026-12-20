@file:Suppress("MagicNumber") // Coordinates and proportions in the character's 100-unit design grid.

package com.manikant.valo.core.designsystem.character

// Valo's face (eye, mouth, brows), the sleep particles and the sparkle.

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

/** The face: a soft head with a long snout, tucked toward the body as Valo curls. */
internal fun DrawScope.drawHead(pose: ValoPose, colors: ValoColors.CharacterColors) {
    // The head stays solid while tucked (Resting) and fades only as Valo closes into a ball (Guarding).
    val alpha = (1f - (pose.curl - HEAD_FADE_FROM) / (1f - HEAD_FADE_FROM)).coerceIn(0f, 1f)
    if (alpha <= 0f) return
    val center = Offset(lerpF(30f, 42f, pose.curl), lerpF(60f, 66f, pose.curl))
    rotate(degrees = pose.headTilt, pivot = center) {
        translate(left = center.x - 30f, top = center.y - 60f) {
            val snout = Path().apply {
                moveTo(22f, 54f)
                quadraticTo(8f, 58f, 5f, 66f)
                quadraticTo(10f, 71f, 24f, 70f)
                close()
            }
            drawPath(snout, colors.face, alpha = alpha)
            drawOval(colors.face, topLeft = Offset(16f, 47f), size = Size(30f, 26f), alpha = alpha)
            drawCircle(colors.eye, 1.6f, Offset(6f, 65f), alpha = alpha)
            drawOval(colors.blush, topLeft = Offset(27f, 62f), size = Size(7f, 3.6f), alpha = alpha * 0.7f)
            drawEye(pose, colors, alpha)
            drawMouth(pose, colors, alpha)
            if (pose.browSoft > 0f) drawBrow(pose, colors, alpha)
        }
    }
}

private fun DrawScope.drawEye(pose: ValoPose, colors: ValoColors.CharacterColors, alpha: Float) {
    val center = Offset(29f + pose.gazeX * 1.4f, 56f + pose.gazeY * 1.2f)
    val radius = 3.8f
    if (pose.eyeOpen < CLOSED_EYE) {
        drawArc(
            color = colors.eye,
            startAngle = 10f,
            sweepAngle = 160f,
            useCenter = false,
            topLeft = Offset(center.x - radius, center.y - radius),
            size = Size(radius * 2, radius * 2),
            style = Stroke(width = 1.3f, cap = StrokeCap.Round),
            alpha = alpha,
        )
        return
    }
    val height = radius * 2 * pose.eyeOpen
    drawOval(colors.eye, Offset(center.x - radius, center.y - height / 2), Size(radius * 2, height), alpha = alpha)
    drawCircle(colors.eyeHighlight, 1.3f, Offset(center.x - 1.2f, center.y - 1.2f * pose.eyeOpen), alpha = alpha)
}

private fun DrawScope.drawMouth(pose: ValoPose, colors: ValoColors.CharacterColors, alpha: Float) {
    if (pose.mouthOpen > OPEN_MOUTH) {
        val height = 0.8f + 3f * pose.mouthOpen
        drawOval(colors.eye, Offset(15f, 68f - height / 2), Size(5f, height), alpha = alpha)
        return
    }
    // A closed mouth always curves up a little or stays level: never a frown.
    val smile = Path().apply {
        moveTo(14f, 68f)
        quadraticTo(17.5f, 68f + 2.4f * pose.smile, 21f, 68f)
    }
    drawPath(smile, colors.eye, style = Stroke(width = 1.1f, cap = StrokeCap.Round), alpha = alpha)
}

/** Soft brows: the inner end a little raised, the look of gentle concern. */
private fun DrawScope.drawBrow(pose: ValoPose, colors: ValoColors.CharacterColors, alpha: Float) {
    val brow = Path().apply {
        moveTo(24.5f, 50.5f - 1.6f * pose.browSoft)
        quadraticTo(29f, 49f - 1.2f * pose.browSoft, 33.5f, 50.5f)
    }
    drawPath(brow, colors.scaleShade, style = Stroke(width = 1.2f, cap = StrokeCap.Round), alpha = alpha)
}

/** Three "z"s drifting up from the sleeping head. */
internal fun DrawScope.drawSleepParticles(pose: ValoPose, colors: ValoColors.CharacterColors) {
    repeat(SLEEP_PARTICLES) { index ->
        val phase = (pose.particlePhase + index.toFloat() / SLEEP_PARTICLES) % 1f
        val size = 3f + index * 1.2f
        val at = Offset(36f + index * 7f + phase * 4f, 40f - index * 6f - phase * 10f)
        val z = Path().apply {
            moveTo(at.x, at.y)
            lineTo(at.x + size, at.y)
            lineTo(at.x, at.y + size)
            lineTo(at.x + size, at.y + size)
        }
        drawPath(
            z,
            colors.scaleShade,
            style = Stroke(width = 1.1f, cap = StrokeCap.Round),
            alpha = 1f - phase * 0.8f,
        )
    }
}

internal fun DrawScope.drawSparkle(at: Offset, radius: Float, colors: ValoColors.CharacterColors) {
    val sparkle = Path().apply {
        moveTo(at.x, at.y - radius)
        lineTo(at.x + radius * 0.25f, at.y - radius * 0.25f)
        lineTo(at.x + radius, at.y)
        lineTo(at.x + radius * 0.25f, at.y + radius * 0.25f)
        lineTo(at.x, at.y + radius)
        lineTo(at.x - radius * 0.25f, at.y + radius * 0.25f)
        lineTo(at.x - radius, at.y)
        lineTo(at.x - radius * 0.25f, at.y - radius * 0.25f)
        close()
    }
    drawPath(sparkle, colors.eyeHighlight)
}

private const val CLOSED_EYE = 0.15f
private const val HEAD_FADE_FROM = 0.7f
private const val OPEN_MOUTH = 0.05f
private const val SLEEP_PARTICLES = 3

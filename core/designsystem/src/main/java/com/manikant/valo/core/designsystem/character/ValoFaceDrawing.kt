@file:Suppress("MagicNumber") // Coordinates and proportions in the character's 100-unit design grid.

package com.manikant.valo.core.designsystem.character

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import com.manikant.valo.core.designsystem.theme.ValoColors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

// Valo's face, lock badge, padlock, sparkles, thought dots and sleep particles; the coin is in ValoCoinDrawing.kt.

internal fun DrawScope.drawFace(pose: ValoPose, colors: ValoColors.CharacterColors) {
    drawEyes(pose, colors)
    if (pose.browSoft > 0f) {
        val stroke = Stroke(width = 1.4f, cap = StrokeCap.Round)
        drawPath(curve(37f, 38.5f, 41f, 36.5f, 45f, 38f), colors.coinEdge, alpha = pose.browSoft, style = stroke)
        drawPath(curve(55f, 38f, 59f, 36.5f, 63f, 38.5f), colors.coinEdge, alpha = pose.browSoft, style = stroke)
    }
    listOf(34f, 66f).forEach { x ->
        drawOval(colors.blush, Offset(x - 3.6f, 52f), Size(7.2f, 4f), alpha = BLUSH_ALPHA)
    }
    if (pose.mouthOpen > OPEN_MOUTH) {
        val height = 1.6f + 4.8f * pose.mouthOpen
        drawOval(colors.eye, Offset(46.6f, 57f - height / 2), Size(6.8f, height))
        return
    }
    // A closed mouth always curves up a little or stays level: never a frown.
    drawPath(
        curve(43f, 56.5f, 50f, 56.7f + 4.3f * pose.smile, 57f, 56.5f),
        colors.eye,
        style = Stroke(width = 1.6f, cap = StrokeCap.Round),
    )
}

private fun DrawScope.drawEyes(pose: ValoPose, colors: ValoColors.CharacterColors) {
    val stroke = Stroke(width = 1.8f, cap = StrokeCap.Round)
    when {
        pose.eyeSmile > HALF -> listOf(41f, 59f).forEach { x ->
            drawPath(curve(x - 3.5f, 46f, x, 41.5f, x + 3.5f, 46f), colors.eye, style = stroke)
        }

        pose.eyeOpen < CLOSED_EYE -> listOf(41f, 59f).forEach { x ->
            drawPath(curve(x - 3.5f, 45f, x, 48.5f, x + 3.5f, 45f), colors.eye, style = stroke)
        }

        else -> listOf(41f, 59f).forEach { x ->
            val center = Offset(x + pose.gazeX * 1.6f, 45f + pose.gazeY * 1.6f)
            val height = 8.4f * pose.eyeOpen
            drawOval(colors.eye, Offset(center.x - 3.4f, center.y - height / 2), Size(6.8f, height))
            drawCircle(colors.eyeHighlight, 1.3f, Offset(center.x - 1f, center.y - 1.6f * pose.eyeOpen))
        }
    }
}

/** The lock badge (Proud: offline, nothing leaves the phone). */
internal fun DrawScope.drawLock(glint: Float, colors: ValoColors.CharacterColors) {
    val at = Offset(74f, 70f)
    drawCircle(colors.badge, 7.5f, at)
    drawArc(
        colors.eyeHighlight,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(at.x - 2.7f, at.y - 4.7f),
        size = Size(5.4f, 5.4f),
        style = Stroke(width = 1.4f),
    )
    drawRoundRect(colors.eyeHighlight, Offset(at.x - 3.8f, at.y - 1.2f), Size(7.6f, 5.6f), CornerRadius(1.2f, 1.2f))
    if (glint > 0f) drawSparkle(Offset(at.x + 6f, at.y - 7f), 3f * glint, colors.coinLight)
}

/**
 * The padlock and the hands holding it. While unlocking ([ValoPose.unlock]) the shackle lifts
 * first, then the padlock drops, shrinks and fades as the hands open out.
 */
internal fun DrawScope.drawPadlockInHands(pose: ValoPose, colors: ValoColors.CharacterColors) {
    val shackle = ValoPose.phase(pose.unlock, 0f, UNLOCK_SHACKLE_TO)
    val drop = ValoPose.phase(pose.unlock, UNLOCK_SHACKLE_TO, 1f)
    if (drop < 1f) {
        translate(top = UNLOCK_DROP * drop) {
            scale(1f - UNLOCK_SHRINK * drop, pivot = PADLOCK_CENTER) {
                drawPadlock(pose.lockGlint, colors, shackleLift = UNLOCK_SHACKLE_LIFT * shackle, alpha = 1f - drop)
            }
        }
    }
    PADLOCK_HANDS.forEachIndexed { index, at ->
        val out = if (index == 0) -UNLOCK_HANDS_OUT else UNLOCK_HANDS_OUT
        drawHand(at + Offset(out * drop, 0f), colors)
    }
}

/**
 * The app lock's padlock (Locked), held in front of the lower coin below the smile: a steel
 * shackle, an ink body with a soft top highlight, and a gold keyhole. [glint] sparkles at its corner.
 * While it comes off, the shackle rises by [shackleLift] grid units and it all fades to [alpha].
 */
internal fun DrawScope.drawPadlock(
    glint: Float,
    colors: ValoColors.CharacterColors,
    shackleLift: Float = 0f,
    alpha: Float = 1f,
) {
    val shackle = Path().apply {
        moveTo(43.5f, 70f - shackleLift)
        lineTo(43.5f, 66.5f - shackleLift)
        cubicTo(43.5f, 59.5f - shackleLift, 56.5f, 59.5f - shackleLift, 56.5f, 66.5f - shackleLift)
        lineTo(56.5f, 70f - shackleLift)
    }
    drawPath(shackle, colors.thought, alpha = alpha, style = Stroke(width = 3.4f, cap = StrokeCap.Round))
    val body = Offset(39.5f, 67.5f)
    val size = Size(21f, 16.5f)
    drawRoundRect(colors.badge, body, size, CornerRadius(3.6f, 3.6f), alpha = alpha)
    drawRoundRect(
        colors.eyeHighlight,
        body + Offset(2.6f, 1.8f),
        Size(size.width - 5.2f, 1.6f),
        CornerRadius(0.8f, 0.8f),
        alpha = 0.3f * alpha,
    )
    drawCircle(colors.coin, 2.3f, Offset(50f, 74.2f), alpha = alpha)
    drawRoundRect(colors.coin, Offset(49f, 74.5f), Size(2f, 4.8f), CornerRadius(1f, 1f), alpha = alpha)
    if (glint > 0f) drawSparkle(Offset(61.5f, 64.5f), 3.4f * glint, colors.coinLight)
}

/** Three dots bobbing up from the coin while a tool runs. */
internal fun DrawScope.drawThoughtDots(pose: ValoPose, colors: ValoColors.CharacterColors) {
    listOf(Offset(76f, 16f), Offset(84f, 11f), Offset(92f, 6f)).forEachIndexed { index, at ->
        val bob = abs(sin(((pose.shinePhase + index / 3f) % 1f) * PI.toFloat()))
        drawCircle(colors.thought, 2.6f, at - Offset(0f, 3f * bob), alpha = 0.35f + 0.65f * bob)
    }
}

/** Three "z"s drifting up from the sleeping coin. */
internal fun DrawScope.drawSleepParticles(pose: ValoPose, colors: ValoColors.CharacterColors) {
    repeat(SLEEP_PARTICLES) { index ->
        val phase = (pose.particlePhase + index.toFloat() / SLEEP_PARTICLES) % 1f
        val size = 4f + index * 1.2f
        val at = Offset(62f + index * 8f + phase * 4f, 50f - index * 9f - phase * 10f)
        val z = Path().apply {
            moveTo(at.x, at.y)
            lineTo(at.x + size, at.y)
            lineTo(at.x, at.y + size)
            lineTo(at.x + size, at.y + size)
        }
        drawPath(
            z,
            colors.thought,
            style = Stroke(width = 1.6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            alpha = 1f - phase * 0.8f,
        )
    }
}

internal fun DrawScope.drawSparkle(at: Offset, radius: Float, color: Color) {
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
    drawPath(sparkle, color)
}

/** A quadratic curve from (x0, y0) through the control point to (x1, y1). */
internal fun curve(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float) = Path().apply {
    moveTo(x0, y0)
    quadraticTo(cx, cy, x1, y1)
}

private const val HALF = 0.5f
private const val CLOSED_EYE = 0.15f
private const val OPEN_MOUTH = 0.05f
private const val SLEEP_PARTICLES = 3

/** Where the hands hold the padlock, on either side of its body. */
private val PADLOCK_HANDS = listOf(Offset(38.5f, 75f), Offset(61.5f, 75f))
private val PADLOCK_CENTER = Offset(50f, 74f)

// The unlock: the shackle lifts in the first part, then the padlock drops this far and shrinks.
private const val UNLOCK_SHACKLE_TO = 0.35f
private const val UNLOCK_SHACKLE_LIFT = 4f
private const val UNLOCK_DROP = 14f
private const val UNLOCK_SHRINK = 0.45f
private const val UNLOCK_HANDS_OUT = 8f

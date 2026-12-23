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

// Valo the coin: a gold coin with a face, small hands and feet. The rim can carry the money map.

/**
 * Draws Valo in [pose]. [ringColors] and [shares] are the payment channels and their shares of
 * this cycle's spending; when any share is above zero the rim shows them as a ring.
 */
internal fun DrawScope.drawValo(
    pose: ValoPose,
    colors: ValoColors.CharacterColors,
    ringColors: List<Color>,
    shares: List<Float>,
) {
    drawShadow(pose, colors)
    translate(top = -pose.lift) {
        rotate(degrees = pose.lean, pivot = GROUND) {
            scale(pose.bodyScale, pivot = GROUND) {
                if (pose.lying) drawLyingCoin(colors) else drawStandingCoin(pose, colors, ringColors, shares)
            }
        }
    }
    if (pose.thinking) drawThoughtDots(pose, colors)
    if (pose.sleeping) drawSleepParticles(pose, colors)
}

private fun DrawScope.drawShadow(pose: ValoPose, colors: ValoColors.CharacterColors) {
    val radiusX = if (pose.lying) 34f else 28f - pose.lift * 0.8f
    drawOval(colors.eye, Offset(50f - radiusX, 87.8f), Size(radiusX * 2, 6.4f), alpha = SHADOW_ALPHA)
}

private fun DrawScope.drawStandingCoin(
    pose: ValoPose,
    colors: ValoColors.CharacterColors,
    ringColors: List<Color>,
    shares: List<Float>,
) {
    drawFeet(colors)
    if (pose.showsShield) {
        listOf(Offset(28f, 40f), Offset(72f, 40f)).forEach { drawHand(it, colors) }
    } else if (!pose.padlock) {
        val y = lerpF(58f, 40f, pose.armsUp)
        drawHand(Offset(lerpF(17f, 16f, pose.armsUp), y), colors)
        if (!pose.chinHand) drawHand(Offset(lerpF(83f, 84f, pose.armsUp), y), colors)
    }
    // A flip turns the coin about its vertical axis; at the edge a sliver stays visible.
    val turn = max(abs(cos(pose.flip * PI.toFloat())), MIN_TURN)
    scale(scaleX = turn, scaleY = 1f, pivot = CENTER) {
        drawCoinBody(pose, colors, ringColors, shares)
        if (pose.showsShield) {
            drawShield(colors)
        } else {
            rotate(degrees = pose.faceTilt, pivot = CENTER) { drawFace(pose, colors) }
        }
    }
    if (pose.showsShield) {
        listOf(Offset(28f, 40f), Offset(72f, 40f)).forEach { drawHand(it, colors) }
        return
    }
    if (pose.padlock) {
        drawPadlock(pose.lockGlint, colors)
        PADLOCK_HANDS.forEach { drawHand(it, colors) }
    }
    if (pose.chinHand) drawHand(Offset(62f, 67f), colors, radius = 4.6f)
    if (pose.lock) drawLock(pose.lockGlint, colors)
    if (pose.sparkle > 0f) {
        drawSparkle(Offset(78f, 22f), 5f * pose.sparkle, colors.coinLight)
        drawSparkle(Offset(86f, 32f), 2.6f * pose.sparkle, colors.coinLight)
        drawSparkle(Offset(20f, 26f), 2.2f * pose.sparkle, colors.coinLight)
    }
}

private fun DrawScope.drawFeet(colors: ValoColors.CharacterColors) {
    listOf(38f, 55f).forEach { x ->
        drawRoundRect(colors.coinEdge, Offset(x, 76f), Size(7f, 9f), CornerRadius(3.5f, 3.5f))
        drawOval(colors.coinEdge, Offset(x + 3.5f - 5.6f, 85.5f - 2.6f), Size(11.2f, 5.2f))
    }
}

private fun DrawScope.drawHand(at: Offset, colors: ValoColors.CharacterColors, radius: Float = 4.4f) {
    drawCircle(colors.coinShade, radius, at)
    drawCircle(colors.coinEdge, radius, at, style = Stroke(width = 1f))
}

/** The rim (with its reeded edge and, given shares, the money ring) and the raised face. */
private fun DrawScope.drawCoinBody(
    pose: ValoPose,
    colors: ValoColors.CharacterColors,
    ringColors: List<Color>,
    shares: List<Float>,
) {
    drawCircle(colors.coinEdge, RADIUS, CENTER + Offset(0f, THICKNESS))
    drawCircle(
        Brush.radialGradient(
            0f to colors.coinLight,
            0.5f to colors.coin,
            1f to colors.coinShade,
            center = CENTER + Offset(-9f, -12f),
            radius = RADIUS * 1.6f,
        ),
        RADIUS,
        CENTER,
    )
    repeat(REEDS) { index ->
        val angle = 2 * PI.toFloat() * index / REEDS
        val direction = Offset(cos(angle), sin(angle))
        drawLine(
            colors.coinEdge,
            CENTER + direction * (RADIUS - 2.2f),
            CENTER + direction * RADIUS,
            strokeWidth = 0.8f,
            alpha = REED_ALPHA,
        )
    }
    if (!pose.showsShield) drawRing(ringColors, shares)
    drawCircle(
        Brush.radialGradient(
            0f to colors.faceLight,
            0.55f to colors.face,
            1f to colors.faceShade,
            center = CENTER + Offset(-5f, -8f),
            radius = FACE_RADIUS * 1.5f,
        ),
        FACE_RADIUS,
        CENTER,
    )
    drawCircle(colors.coinShade, FACE_RADIUS, CENTER, style = Stroke(width = 1.2f))
    drawArc(
        colors.eyeHighlight,
        startAngle = 219.5f,
        sweepAngle = 65.5f,
        useCenter = false,
        topLeft = CENTER - Offset(22f, 22f),
        size = Size(44f, 44f),
        alpha = 0.55f,
        style = Stroke(width = 2.2f, cap = StrokeCap.Round),
    )
    if (pose.shine > 0f) drawShine(pose, colors)
}

/** A shine sweeping across the face, at [ValoPose.shinePhase]. */
private fun DrawScope.drawShine(pose: ValoPose, colors: ValoColors.CharacterColors) {
    val face = Path().apply { addOval(Rect(CENTER, FACE_RADIUS)) }
    clipPath(face) {
        val dx = lerpF(-36f, 36f, pose.shinePhase)
        val band = Path().apply {
            moveTo(22f + dx, 70f)
            lineTo(44f + dx, 18f)
            lineTo(54f + dx, 18f)
            lineTo(32f + dx, 70f)
            close()
        }
        drawPath(band, colors.eyeHighlight, alpha = SHINE_ALPHA * pose.shine)
    }
}

/** The money map on the rim: one arc per channel, sized by its share, from the top, clockwise. */
private fun DrawScope.drawRing(ringColors: List<Color>, shares: List<Float>) {
    val total = shares.sumOf { it.coerceAtLeast(0f).toDouble() }.toFloat()
    if (total <= 0f || ringColors.isEmpty()) return
    val ring = RADIUS - 1.6f
    var start = -90f
    shares.forEachIndexed { index, share ->
        val sweep = 360f * share.coerceAtLeast(0f) / total
        if (sweep > RING_GAP) {
            drawArc(
                ringColors[index % ringColors.size],
                startAngle = start + RING_GAP / 2,
                sweepAngle = sweep - RING_GAP,
                useCenter = false,
                topLeft = CENTER - Offset(ring, ring),
                size = Size(ring * 2, ring * 2),
                style = Stroke(width = 3.2f),
            )
        }
        start += sweep
    }
}

/** The shield side: the scam help's red shield with a tick, held up in both hands. */
private fun DrawScope.drawShield(colors: ValoColors.CharacterColors) {
    val shield = Path().apply {
        moveTo(50f, 27f)
        lineTo(66f, 33f)
        lineTo(66f, 46f)
        cubicTo(66f, 56f, 59f, 62f, 50f, 66f)
        cubicTo(41f, 62f, 34f, 56f, 34f, 46f)
        lineTo(34f, 33f)
        close()
    }
    drawPath(shield, colors.shield)
    drawPath(shield, colors.shieldEdge, style = Stroke(width = 1.2f))
    val tick = Path().apply {
        moveTo(42.5f, 46.5f)
        lineTo(48f, 52f)
        lineTo(58f, 40.5f)
    }
    drawPath(tick, colors.eyeHighlight, style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Lying flat and asleep (Resting). */
private fun DrawScope.drawLyingCoin(colors: ValoColors.CharacterColors) {
    drawOval(colors.coinEdge, Offset(18f, 67f), Size(64f, 18f))
    drawOval(
        Brush.radialGradient(
            0f to colors.coinLight,
            0.5f to colors.coin,
            1f to colors.coinShade,
            center = Offset(40f, 66f),
            radius = 50f,
        ),
        Offset(18f, 60f),
        Size(64f, 24f),
    )
    drawOval(
        Brush.radialGradient(
            0f to colors.faceLight,
            0.55f to colors.face,
            1f to colors.faceShade,
            center = Offset(44f, 68f),
            radius = 40f,
        ),
        Offset(23f, 62.4f),
        Size(54f, 19.2f),
    )
    drawOval(colors.coinShade, Offset(23f, 62.4f), Size(54f, 19.2f), style = Stroke(width = 1.1f))
    val stroke = Stroke(width = 1.5f, cap = StrokeCap.Round)
    drawPath(curve(40f, 70f, 43.5f, 73f, 47f, 70f), colors.eye, style = stroke)
    drawPath(curve(53f, 70f, 56.5f, 73f, 60f, 70f), colors.eye, style = stroke)
    drawPath(curve(47f, 76f, 50f, 77.2f, 53f, 76f), colors.eye, style = stroke)
    listOf(36f, 64f).forEach { x -> drawOval(colors.blush, Offset(x - 3f, 72.6f), Size(6f, 2.8f), alpha = BLUSH_ALPHA) }
}

/** Where the hands hold the padlock, on either side of its body. */
private val PADLOCK_HANDS = listOf(Offset(38.5f, 75f), Offset(61.5f, 75f))

internal fun lerpF(start: Float, stop: Float, fraction: Float): Float = start + (stop - start) * fraction

private val CENTER = Offset(50f, 48f)
private val GROUND = Offset(50f, 86f)
private const val RADIUS = 31f
private const val FACE_RADIUS = 26.4f
private const val THICKNESS = 3f
private const val REEDS = 48
private const val REED_ALPHA = 0.55f
private const val RING_GAP = 4.3f
private const val SHINE_ALPHA = 0.35f
private const val SHADOW_ALPHA = 0.13f
internal const val BLUSH_ALPHA = 0.75f
private const val MIN_TURN = 0.08f

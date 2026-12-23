package com.manikant.valo.core.designsystem.character

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The coin's reeded edge: [count] short strokes from [innerRadius] to [outerRadius] around
 * [center]. Valo's rim uses it, and so does the safe-to-spend chart's coin ring.
 */
internal fun DrawScope.drawReeds(
    center: Offset,
    innerRadius: Float,
    outerRadius: Float,
    count: Int,
    color: Color,
    strokeWidth: Float,
    alpha: Float,
) {
    repeat(count) { index ->
        val angle = 2 * PI.toFloat() * index / count
        val direction = Offset(cos(angle), sin(angle))
        drawLine(color, center + direction * innerRadius, center + direction * outerRadius, strokeWidth, alpha = alpha)
    }
}

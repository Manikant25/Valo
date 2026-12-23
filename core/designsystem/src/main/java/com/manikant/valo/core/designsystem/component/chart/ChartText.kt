package com.manikant.valo.core.designsystem.component.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures

/** The text styles a canvas chart writes in, and its measurer. */
internal class ChartText(
    val measurer: TextMeasurer,
    val small: TextStyle,
    val strong: TextStyle,
    val accent: TextStyle,
    val flag: TextStyle,
    val hidden: Boolean,
) {
    fun shown(value: ChartValue): String = if (hidden) value.masked else value.text
}

@Composable
internal fun rememberChartText(): ChartText {
    val colors = ValoTheme.colors
    val small = ValoTheme.typography.caption.withTabularFigures().copy(color = colors.content.secondary)
    return ChartText(
        measurer = rememberTextMeasurer(),
        small = small,
        strong = small.copy(color = colors.content.primary, fontWeight = FontWeight.SemiBold),
        accent = small.copy(color = colors.accent.primary, fontWeight = FontWeight.SemiBold),
        flag = small.copy(color = colors.status.critical, fontWeight = FontWeight.Bold),
        hidden = LocalPrivacyMode.current,
    )
}

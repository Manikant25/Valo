package com.manikant.valo.feature.home.impl.trends

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.CategoryMove
import com.manikant.valo.domain.engines.DaySlot
import com.manikant.valo.domain.engines.PayeeMove
import com.manikant.valo.domain.engines.RhythmGrid
import com.manikant.valo.domain.engines.Trend
import com.manikant.valo.domain.engines.TrendDirection
import com.manikant.valo.feature.home.impl.R
import com.manikant.valo.feature.home.impl.categoryName
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.math.abs
import kotlin.math.pow

/** "All trends": every trend as a row that opens to its chart and detail; the first starts open. */
@Composable
internal fun AllTrends(trends: List<Trend>, asOf: LocalDate, modifier: Modifier = Modifier) {
    if (trends.isEmpty()) return
    var open by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.testTag(TRENDS_ALL_TAG), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        Text(
            text = stringResource(R.string.trends_all_title),
            modifier = Modifier.semantics { heading() },
            style = ValoTheme.typography.titleMd,
            color = ValoTheme.colors.content.primary,
        )
        trends.forEachIndexed { i, trend ->
            TrendRow(trend, asOf, hot = i == 0, expanded = i == open, onToggle = { open = if (open == i) -1 else i })
        }
    }
}

@Composable
private fun TrendRow(trend: Trend, asOf: LocalDate, hot: Boolean, expanded: Boolean, onToggle: () -> Unit) {
    val label = trendLabel(trend, asOf, hot)
    val colors = label.direction.colors()
    val turn by animateFloatAsState(if (expanded) HALF_TURN else 0f, label = "chevron")
    ValoCard(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = TREND_TOUCH_TARGET)
                .clickable(role = Role.Button, onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            Box(
                Modifier.size(ICON_BOX).background(colors.container, ValoTheme.shapes.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label.direction.symbol(),
                    style = ValoTheme.typography.titleSm,
                    color = colors.onContainer,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(label.eyebrow, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary)
                Text(label.headline, style = ValoTheme.typography.bodyLg, color = ValoTheme.colors.content.primary)
            }
            Chevron(ValoTheme.colors.content.secondary, Modifier.rotate(turn))
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit =
            shrinkVertically() + fadeOut(),
        ) {
            Column(
                Modifier.padding(top = ValoTheme.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
            ) {
                TrendSparkline(
                    series = trend.series,
                    direction = label.direction,
                    description = stringResource(R.string.trends_chart_label, label.headline),
                    modifier = Modifier.fillMaxWidth().height(SPARK_HEIGHT),
                )
                Text(label.detail, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.primary)
            }
        }
    }
}

/** A small down-pointing chevron, turned up when its row is open. */
@Composable
private fun Chevron(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(CHEVRON)) {
        val path = Path().apply {
            moveTo(size.width * CHEVRON_LEFT, size.height * CHEVRON_TOP)
            lineTo(size.width / 2, size.height * CHEVRON_BOTTOM)
            lineTo(size.width * (1 - CHEVRON_LEFT), size.height * CHEVRON_TOP)
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** ↑ for more spending, ↓ for less, ↻ for a regular payment. */
private fun TrendDirection.symbol(): String = when (this) {
    TrendDirection.MORE -> "↑"
    TrendDirection.LESS -> "↓"
    TrendDirection.NEUTRAL -> "↻"
}

internal const val TRENDS_ALL_TAG = "trends-all"
private const val HALF_TURN = 180f
private const val CHEVRON_LEFT = 0.25f
private const val CHEVRON_TOP = 0.38f
private const val CHEVRON_BOTTOM = 0.62f
private val CHEVRON = 20.dp
private val ICON_BOX = 36.dp
private val SPARK_HEIGHT = 64.dp

@ValoPreviews
@Composable
private fun AllTrendsPreview() = SectionPreview { AllTrends(TrendsPreviewData.trends, TrendsPreviewData.view.asOf) }

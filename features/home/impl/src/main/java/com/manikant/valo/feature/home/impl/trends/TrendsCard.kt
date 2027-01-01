package com.manikant.valo.feature.home.impl.trends

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.Trend
import com.manikant.valo.domain.engines.TrendsView
import com.manikant.valo.feature.home.impl.CardTitle
import com.manikant.valo.feature.home.impl.HomeCard
import com.manikant.valo.feature.home.impl.R
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * Home's Trends card: the day's hot trend (and up to [SHOWN_TRENDS] - 1 more a swipe or a dot
 * away), each as a headline, one line of detail, a pill and a small chart against the usual line.
 * A tap anywhere but the dots opens the Trends page ([onOpenTrends]); without one the card is
 * plain. With no trend but a month to compare with, the card stays, quiet, as the way into the
 * Trends page's charts; with neither, nothing shows.
 */
@Composable
internal fun TrendsCard(trends: TrendsView, onOpenTrends: (() -> Unit)?, modifier: Modifier = Modifier) {
    val shown = trends.trends.take(SHOWN_TRENDS)
    if (shown.isEmpty()) {
        if (trends.hasPage) QuietTrendsCard(onOpenTrends, modifier)
        return
    }
    val pager = rememberPagerState { shown.size }
    val scope = rememberCoroutineScope()
    HomeCard(modifier.testTag(TRENDS_CARD_TAG), onTap = { onOpenTrends?.invoke() }, pressable = onOpenTrends != null) {
        CardTitle(stringResource(R.string.trends_card_title))
        HorizontalPager(
            state = pager,
            pageSpacing = ValoTheme.spacing.lg,
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(top = ValoTheme.spacing.xs),
        ) { page ->
            TrendPage(shown[page], trends.asOf, hot = page == 0)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = ValoTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (shown.size > 1) {
                shown.indices.forEach { index ->
                    PageDot(
                        selected = pager.currentPage == index,
                        description = stringResource(R.string.trends_show, index + 1, shown.size),
                        onClick = { scope.launch { pager.animateScrollToPage(index) } },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            if (onOpenTrends != null) {
                SeeAllLink(stringResource(R.string.trends_see_all), onOpenTrends)
            }
        }
    }
}

/** No trend stands out today: a quiet line and the way into the charts. */
@Composable
private fun QuietTrendsCard(onOpenTrends: (() -> Unit)?, modifier: Modifier = Modifier) {
    HomeCard(modifier.testTag(TRENDS_CARD_TAG), onTap = { onOpenTrends?.invoke() }, pressable = onOpenTrends != null) {
        CardTitle(stringResource(R.string.trends_card_title))
        Text(
            text = stringResource(R.string.trends_quiet_title),
            modifier = Modifier.padding(top = ValoTheme.spacing.xs),
            style = ValoTheme.typography.headlineSm,
            color = ValoTheme.colors.content.primary,
        )
        Text(
            text = stringResource(R.string.trends_quiet_card_body),
            modifier = Modifier.padding(top = ValoTheme.spacing.xs),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        if (onOpenTrends != null) {
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                SeeAllLink(stringResource(R.string.trends_see_charts), onOpenTrends)
            }
        }
    }
}

/** One trend: its label and pill, headline, detail and chart. */
@Composable
internal fun TrendPage(trend: Trend, asOf: LocalDate, hot: Boolean, modifier: Modifier = Modifier) {
    val label = trendLabel(trend, asOf, hot)
    val colors = label.direction.colors()
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label.eyebrow.uppercase(),
                modifier = Modifier.weight(1f),
                style = ValoTheme.typography.labelSm,
                color = colors.onContainer,
            )
            Text(
                text = label.pill,
                modifier = Modifier
                    .background(colors.container, ValoTheme.shapes.chip)
                    .padding(horizontal = ValoTheme.spacing.sm, vertical = ValoTheme.spacing.xxs),
                style = ValoTheme.typography.labelLg,
                color = colors.onContainer,
            )
        }
        Text(
            text = label.headline,
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            // Two lines for every page, so the card keeps its height as it pages.
            minLines = 2,
            style = ValoTheme.typography.headlineSm,
            color = ValoTheme.colors.content.primary,
        )
        Text(
            text = label.detail,
            modifier = Modifier.padding(top = ValoTheme.spacing.xs),
            minLines = 2,
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        TrendSparkline(
            series = trend.series,
            direction = label.direction,
            description = stringResource(R.string.trends_chart_label, label.headline),
            modifier = Modifier
                .padding(top = ValoTheme.spacing.md)
                .fillMaxWidth()
                .height(SPARK_HEIGHT),
        )
    }
}

@Composable
private fun SeeAllLink(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = TOUCH_TARGET)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = ValoTheme.spacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = ValoTheme.typography.labelLg, color = ValoTheme.colors.accent.primary)
    }
}

/** A page dot in a 48 dp target: the current one is a wider bronze bar. */
@Composable
private fun PageDot(selected: Boolean, description: String, onClick: () -> Unit) {
    val width by animateDpAsState(if (selected) DOT_SELECTED else DOT, label = "dot width")
    val color by animateColorAsState(
        if (selected) ValoTheme.colors.accent.primary else ValoTheme.colors.border.strong,
        label = "dot color",
    )
    Box(
        modifier = Modifier
            .size(width = DOT_TARGET_WIDTH, height = TOUCH_TARGET)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics {
                contentDescription = description
                this.selected = selected
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(width)
                .height(DOT)
                .background(color, ValoTheme.shapes.chip),
        )
    }
}

/** The hot trend and a few more: the Trends page has the rest. */
internal const val SHOWN_TRENDS = 4
internal const val TRENDS_CARD_TAG = "home-trends"
private val SPARK_HEIGHT = 64.dp
private val TOUCH_TARGET = 48.dp
private val DOT_TARGET_WIDTH = 28.dp
private val DOT = 8.dp
private val DOT_SELECTED = 22.dp

@ValoPreviews
@Composable
private fun TrendsCardPreview(@PreviewParameter(TrendsCardPreviewStates::class) trends: TrendsView) {
    ValoPreviewTheme {
        TrendsCard(trends, onOpenTrends = {}, modifier = Modifier.padding(ValoTheme.spacing.lg))
    }
}

internal class TrendsCardPreviewStates : PreviewParameterProvider<TrendsView> {
    override val values = TrendsPreviewStates().values + TrendsPreviewData.view.copy(trends = emptyList())
}

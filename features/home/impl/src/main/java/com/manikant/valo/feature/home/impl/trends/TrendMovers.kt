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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.style.TextOverflow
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

/**
 * "What moved": each category's change this month so far as a bar, left (moss) for less and right
 * (bronze) for more, from a centre line. Tap a row to read its amounts.
 */
@Composable
internal fun CategoryMovers(categories: List<CategoryMove>, early: Boolean, modifier: Modifier = Modifier) {
    val rows = categories.take(SHOWN_CATEGORIES)
    if (rows.isEmpty()) return
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val scale = rows.maxOf { minOf(abs(it.percent), BAR_CAP) }.coerceAtLeast(MIN_BAR_SCALE).toFloat()
    ValoCard(modifier.testTag(TRENDS_MOVED_TAG)) {
        SectionHeader(
            stringResource(R.string.trends_moved_title),
            stringResource(if (early) R.string.trends_moved_body_early else R.string.trends_moved_body),
        )
        rows.forEachIndexed { i, move ->
            MoverRow(move, scale, selected = i == selected, onClick = { selected = i })
        }
        val move = rows[selected.coerceIn(rows.indices)]
        val name = categoryName(move.categoryId)
        DetailPanel(
            title = name,
            line = if (move.usual.minor > 0) {
                stringResource(
                    if (early) R.string.trends_moved_detail_early else R.string.trends_moved_detail,
                    trendMoney(move.now),
                    trendMoney(move.usual),
                    signedPercent(move.percent),
                )
            } else {
                stringResource(R.string.trends_moved_new, trendMoney(move.now))
            },
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
        )
    }
}

@Composable
private fun MoverRow(move: CategoryMove, scale: Float, selected: Boolean, onClick: () -> Unit) {
    val direction = if (move.percent >= 0) TrendDirection.MORE else TrendDirection.LESS
    val colors = direction.colors()
    val fraction by animateFloatAsState(minOf(abs(move.percent), BAR_CAP) / scale, label = "bar")
    val background by animateColorAsState(
        if (selected) ValoTheme.colors.surface.raised else ValoTheme.colors.surface.card,
        label = "row background",
    )
    val name = categoryName(move.categoryId)
    val percent = signedPercent(move.percent)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TREND_TOUCH_TARGET)
            .background(background, ValoTheme.shapes.md)
            .selectable(selected = selected, role = Role.Button, onClick = onClick)
            .padding(horizontal = ValoTheme.spacing.sm)
            .semantics(mergeDescendants = true) { contentDescription = "$name, $percent" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        Text(
            text = name,
            modifier = Modifier.width(NAME_WIDTH),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.weight(1f).height(BAR_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
                if (move.percent < 0) Bar(fraction, colors.line)
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(ValoTheme.colors.chart.axis))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                if (move.percent >= 0) Bar(fraction, colors.line)
            }
        }
        Text(
            text = percent,
            modifier = Modifier.widthIn(min = PERCENT_WIDTH),
            style = ValoTheme.typography.labelLg,
            color = colors.onContainer,
            textAlign = TextAlign.End,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun Bar(fraction: Float, color: Color) {
    Box(
        Modifier
            .fillMaxWidth(fraction.coerceIn(MIN_BAR, 1f))
            .height(BAR_THICKNESS)
            .background(color, ValoTheme.shapes.chip),
    )
}

/** "Eating out · 14 payments", or "Eating out · none this month" (or last month, early on). */
@Composable
private fun payeeMeta(payee: PayeeMove, early: Boolean): String {
    val category = categoryName(payee.categoryId)
    return when {
        payee.payments > 0 -> pluralStringResource(
            R.plurals.trends_payee_meta,
            payee.payments,
            category,
            payee.payments,
        )

        early -> stringResource(R.string.trends_payee_none_last, category)

        else -> stringResource(R.string.trends_payee_none, category)
    }
}

/** "+42%", "−8%"; past [PERCENT_CAP] just "+999%+", as a bigger number says nothing more. */
internal fun signedPercent(percent: Int): String {
    val sign = if (percent >= 0) "+" else "−"
    return if (abs(percent) > PERCENT_CAP) "$sign$PERCENT_CAP%+" else "$sign${abs(percent)}%"
}

/** "Payees on the move": the payees whose spending changed most, up or down. */
@Composable
internal fun PayeeMovers(payees: List<PayeeMove>, early: Boolean, modifier: Modifier = Modifier) {
    if (payees.isEmpty()) return
    ValoCard(modifier.testTag(TRENDS_PAYEES_TAG)) {
        SectionHeader(
            stringResource(R.string.trends_payees_title),
            stringResource(if (early) R.string.trends_payees_body_early else R.string.trends_payees_body),
        )
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            payees.forEach { PayeeRow(it, early) }
        }
    }
}

@Composable
private fun PayeeRow(payee: PayeeMove, early: Boolean) {
    val more = payee.change.minor >= 0
    val colors = (if (more) TrendDirection.MORE else TrendDirection.LESS).colors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = TREND_TOUCH_TARGET)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Box(
            Modifier
                .size(AVATAR)
                .background(ValoTheme.colors.accent.container, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = payee.payeeName.take(1).uppercase(),
                style = ValoTheme.typography.titleSm,
                color = ValoTheme.colors.accent.onContainer,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                payee.payeeName,
                style = ValoTheme.typography.bodyLg,
                color = ValoTheme.colors.content.primary,
                maxLines = 1,
            )
            Text(
                text = payeeMeta(payee, early),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.secondary,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = (if (more) "+" else "−") + trendMoney(Money(abs(payee.change.minor), payee.change.currency)),
                style = ValoTheme.typography.labelLg,
                color = colors.onContainer,
            )
            Text(
                text = stringResource(
                    if (early) R.string.trends_payee_last else R.string.trends_payee_now,
                    trendMoney(payee.now),
                ),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.secondary,
            )
        }
    }
}

internal const val TRENDS_MOVED_TAG = "trends-moved"
internal const val TRENDS_PAYEES_TAG = "trends-payees"
private const val SHOWN_CATEGORIES = 6
private const val BAR_CAP = 150
private const val MIN_BAR_SCALE = 30
private const val MIN_BAR = 0.04f
private val NAME_WIDTH = 96.dp
private val PERCENT_WIDTH = 56.dp
private const val PERCENT_CAP = 999
private val BAR_HEIGHT = 16.dp
private val BAR_THICKNESS = 10.dp
private val AVATAR = 40.dp

@ValoPreviews
@Composable
private fun CategoryMoversPreview() = SectionPreview {
    CategoryMovers(TrendsPreviewData.view.categories, early = false)
}

@ValoPreviews
@Composable
private fun PayeeMoversPreview() = SectionPreview { PayeeMovers(TrendsPreviewData.view.payees, early = false) }

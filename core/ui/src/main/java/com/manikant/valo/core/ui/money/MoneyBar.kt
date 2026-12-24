package com.manikant.valo.core.ui.money

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.R

/**
 * Spending stacked by channel (APP_SPEC §10.7): a bar whose parts are each channel's share in its
 * `channel.*` colour, and a legend with each channel's icon, name and amount.
 *
 * Screen readers hear the bar as one line of shares ("UPI and transfers, 52 percent; …"), which
 * gives no amount away in privacy mode; each legend row then reads its amount like any
 * [AmountText]. Only positive amounts take up room in the bar (a net refund can't be drawn).
 *
 * With [animateIn], the bar sweeps out from the start to its shares and the legend amounts roll
 * in when it first shows (#211); the sweep is a clip read in the draw phase, and under reduced
 * motion the bar is simply there.
 */
@Composable
fun MoneyBar(
    segments: List<MoneyBarSegment>,
    modifier: Modifier = Modifier,
    onSegmentClick: ((MoneyChannel) -> Unit)? = null,
    animateIn: Boolean = false,
) {
    val drawn = segments.filter { it.amount.minor > 0 }
    val whole = drawn.sumOf { it.amount.minor }
    val parts = drawn.map { segment ->
        stringResource(R.string.money_bar_share, stringResource(segment.channel.label), percentOf(segment, whole))
    }
    val summary = parts.joinToString("; ")
    val sweep = rememberSweep(animateIn)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(BAR_HEIGHT)
                .then(if (animateIn) Modifier.sweep(sweep) else Modifier)
                .clip(ValoTheme.shapes.full)
                .background(ValoTheme.colors.surface.quiet)
                .clearAndSetSemantics { contentDescription = summary },
            horizontalArrangement = Arrangement.spacedBy(SEGMENT_GAP),
        ) {
            drawn.forEach { segment ->
                Box(
                    Modifier
                        .weight(segment.amount.minor.toFloat())
                        .fillMaxHeight()
                        .background(segment.channel.color),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            segments.forEach { segment ->
                LegendRow(
                    segment,
                    onClick = onSegmentClick?.let { click -> { click(segment.channel) } },
                    rolling = animateIn,
                )
            }
        }
    }
}

@Composable
private fun LegendRow(segment: MoneyBarSegment, onClick: (() -> Unit)?, rolling: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .then(
                if (onClick != null) {
                    Modifier
                        .clickable(onClick = onClick)
                        .heightIn(min = ValoTheme.spacing.minTouchTarget)
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        Icon(
            painter = painterResource(segment.channel.icon),
            contentDescription = null,
            tint = segment.channel.color,
            modifier = Modifier.size(LEGEND_ICON_SIZE),
        )
        Text(
            text = stringResource(segment.channel.label),
            modifier = Modifier.weight(1f),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
        AmountText(amount = segment.amount, style = ValoTheme.typography.amountMd, rolling = rolling)
    }
}

/** How far the bar has swept out: 0 to 1 once, when it first shows; always 1 without [animate]. */
@Composable
private fun rememberSweep(animate: Boolean): Animatable<Float, AnimationVector1D> {
    val motion = ValoTheme.motion
    val play = animate && !motion.reduceMotion
    val progress = remember { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(play) {
        if (play) progress.animateTo(1f, tween(SWEEP_MILLIS, SWEEP_DELAY_MILLIS, motion.emphasizedDecelerateEasing))
    }
    return progress
}

/** Shows what follows from the start edge up to [progress] of the width, read at draw time. */
private fun Modifier.sweep(progress: Animatable<Float, AnimationVector1D>): Modifier = drawWithContent {
    val revealed = size.width * progress.value
    val rtl = layoutDirection == LayoutDirection.Rtl
    clipRect(
        left = if (rtl) size.width - revealed else 0f,
        right = if (rtl) size.width else revealed,
    ) { this@drawWithContent.drawContent() }
}

private fun percentOf(segment: MoneyBarSegment, whole: Long): Int =
    if (whole <= 0L) 0 else ((segment.amount.minor * PERCENT + whole / 2) / whole).toInt()

private const val PERCENT = 100L

/** The sweep starts as its card settles, and takes about as long as the amounts' roll. */
private const val SWEEP_MILLIS = 900
private const val SWEEP_DELAY_MILLIS = 200
private val BAR_HEIGHT = 12.dp
private val SEGMENT_GAP = 2.dp
private val LEGEND_ICON_SIZE = 20.dp

@ValoPreviews
@Composable
private fun MoneyBarPreview() {
    ValoPreviewTheme {
        MoneyBar(
            segments = PREVIEW_SEGMENTS,
            modifier = Modifier.padding(ValoTheme.spacing.lg),
        )
    }
}

private val PREVIEW_SEGMENTS = listOf(
    MoneyBarSegment(MoneyChannel.Upi, Money.ofMajor(24_310, Currency.INR)),
    MoneyBarSegment(MoneyChannel.Card, Money.ofMajor(14_950, Currency.INR)),
    MoneyBarSegment(MoneyChannel.Debit, Money.ofMajor(3_200, Currency.INR)),
    MoneyBarSegment(MoneyChannel.Wallet, Money.ofMajor(1_120, Currency.INR)),
    MoneyBarSegment(MoneyChannel.Cash, Money.ofMajor(640, Currency.INR)),
)

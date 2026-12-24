package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.AmountWords
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.AmountText
import com.manikant.valo.core.designsystem.component.Meter
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.chart.ChartValue
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.rollInText
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.assistant.impl.ResultCard.Direction

// The frame every result card shares (K-01): title and period, the hero figure, the chart or its
// list, and a footer with what it is based on, "How Valo got this" and Share (D-05).

/**
 * A result card. [hero] is the figure the eye goes to; [chart] the picture of the figures, and
 * [table] the same figures as a list, so a chart is never the only way to read a number (APP_SPEC
 * §10.8): the switch in the footer flips between them. [extra] stays under either view (status
 * pills, notes). [transactions] and [coveragePercent] fill the footer's basis line. [frame] carries
 * the footer's actions; drawn for a shared picture ([CardFrame.forImage]) the card shows its chart
 * and basis line without buttons.
 */
@Composable
internal fun ResultCardShell(
    title: String,
    period: String,
    frame: CardFrame,
    hero: (@Composable () -> Unit)? = null,
    table: List<TableLine> = emptyList(),
    transactions: Int? = null,
    coveragePercent: Int? = null,
    extra: (@Composable () -> Unit)? = null,
    chart: @Composable () -> Unit,
) {
    var asList by rememberSaveable { mutableStateOf(false) }
    val listShown = asList && table.isNotEmpty() && !frame.forImage
    ValoCard(frame.modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
            CardTitle(title, period)
            hero?.invoke()
            if (listShown) TableView(table) else chart()
            extra?.invoke()
            CardFooter(
                transactions = transactions,
                coveragePercent = coveragePercent,
                actions = if (frame.forImage) {
                    null
                } else {
                    FooterActions(
                        onHowValoGotThis = frame.onHowValoGotThis,
                        onShare = frame.onShare,
                        asList = asList.takeIf { table.isNotEmpty() },
                        onToggle = { asList = !asList },
                    )
                },
            )
        }
    }
}

@Composable
private fun CardTitle(title: String, period: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            modifier = Modifier.weight(1f).padding(end = ValoTheme.spacing.sm).semantics { heading() },
            style = ValoTheme.typography.titleMd,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (period.isNotEmpty()) {
            Text(
                period,
                modifier = Modifier
                    .background(ValoTheme.colors.surface.quiet, ValoTheme.shapes.chip)
                    .padding(horizontal = ValoTheme.spacing.sm, vertical = ValoTheme.spacing.xxs),
                style = ValoTheme.typography.labelSm,
                color = ValoTheme.colors.content.secondary,
                maxLines = 1,
            )
        }
    }
}

/**
 * True while a card is drawn for an answer that just arrived (not a reopened chat): its hero
 * figure rolls up to its value.
 */
internal val LocalCardArriving = staticCompositionLocalOf { false }

/** The hero figure, large, with its words beside it ("₹41,120 spent, 1–23 Dec"). */
@Composable
internal fun Hero(value: ResultCard.Shown, words: String) {
    val arriving = LocalCardArriving.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        val text = rollInText(value.text, enabled = arriving)
        ShownAmount(value, ValoTheme.typography.displayAmount, rolling = arriving, displayText = text)
        Text(
            words,
            modifier = Modifier.padding(bottom = ValoTheme.spacing.xs),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
    }
}

@Composable
private fun TableView(lines: List<TableLine>) {
    Column {
        lines.forEachIndexed { i, line ->
            if (i > 0) HorizontalDivider(color = ValoTheme.colors.border.subtle)
            Row(Modifier.padding(vertical = ValoTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    line.label,
                    modifier = Modifier.weight(1f).padding(end = ValoTheme.spacing.sm),
                    style = ValoTheme.typography.bodyMd,
                )
                AmountText(
                    text = line.value.text,
                    spokenText = line.value.spoken,
                    maskedText = line.value.masked,
                    style = ValoTheme.typography.amountSm,
                )
            }
        }
    }
}

/** The footer's buttons; [asList] is null when the card has no list view. */
private class FooterActions(
    val onHowValoGotThis: (() -> Unit)?,
    val onShare: (() -> Unit)?,
    val asList: Boolean?,
    val onToggle: () -> Unit,
)

@Composable
private fun CardFooter(transactions: Int?, coveragePercent: Int?, actions: FooterActions?) {
    Column {
        HorizontalDivider(color = ValoTheme.colors.border.subtle)
        val basis = listOfNotNull(
            transactions?.let { pluralStringResource(R.plurals.assistant_based_on, it, it) },
            coveragePercent?.let { stringResource(R.string.assistant_coverage, it) },
        )
        if (basis.isNotEmpty()) {
            Row(Modifier.padding(top = ValoTheme.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                coveragePercent?.let {
                    Meter(
                        it / PERCENT,
                        modifier = Modifier.width(COVERAGE_WIDTH),
                        color = ValoTheme.colors.status.positive,
                        thickness = ValoTheme.spacing.xs,
                    )
                    Spacer(Modifier.width(ValoTheme.spacing.sm))
                }
                Caption(basis.joinToString(" · "))
            }
        }
        if (actions != null) FooterButtons(actions)
    }
}

@Composable
private fun FooterButtons(actions: FooterActions) {
    val haptics = LocalValoHaptics.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        actions.onHowValoGotThis?.let {
            TextButton(
                onClick = {
                    haptics.perform(ValoHapticEvent.Tick)
                    it()
                },
            ) {
                Text(stringResource(R.string.assistant_how), style = ValoTheme.typography.labelLg)
            }
        }
        Spacer(Modifier.weight(1f))
        actions.onShare?.let {
            IconButton(onClick = it, modifier = Modifier.testTag(CARD_SHARE_TAG)) {
                Icon(
                    painterResource(com.manikant.valo.core.ui.R.drawable.ic_valo_share),
                    contentDescription = stringResource(R.string.assistant_card_share),
                    tint = ValoTheme.colors.accent.primary,
                    modifier = Modifier.size(ICON),
                )
            }
        }
        val asList = actions.asList
        if (asList != null) {
            IconButton(
                onClick = {
                    haptics.perform(ValoHapticEvent.Tick)
                    actions.onToggle()
                },
            ) {
                Icon(
                    painterResource(if (asList) R.drawable.ic_valo_chart else R.drawable.ic_valo_list),
                    contentDescription = stringResource(
                        if (asList) R.string.assistant_card_show_chart else R.string.assistant_card_show_list,
                    ),
                    tint = ValoTheme.colors.accent.primary,
                    modifier = Modifier.size(ICON),
                )
            }
        }
    }
}

/**
 * Which way a comparison went, with an arrow as well as a tone: less is good news, more is worth a
 * look; never red, because spending isn't an error.
 */
@Composable
internal fun ChangePill(text: String, direction: Direction) {
    val status = ValoTheme.colors.status
    val (container, tint) = when (direction) {
        Direction.LESS -> status.positiveContainer to status.positive
        Direction.MORE -> status.cautionContainer to status.caution
        Direction.SAME -> ValoTheme.colors.surface.quiet to ValoTheme.colors.content.secondary
    }
    Row(
        Modifier
            .semantics(mergeDescendants = true) {}
            .background(container, ValoTheme.shapes.chip)
            .padding(horizontal = ValoTheme.spacing.sm, vertical = ValoTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        if (direction != Direction.SAME) {
            Icon(
                painterResource(
                    if (direction ==
                        Direction.LESS
                    ) {
                        R.drawable.ic_valo_arrow_down
                    } else {
                        R.drawable.ic_valo_arrow_up
                    },
                ),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(PILL_ICON),
            )
        }
        Text(text, style = ValoTheme.typography.labelSm, color = ValoTheme.colors.content.primary)
    }
}

/** A tool's amount as a chart figure: its text, its words for screen readers and its privacy mask. */
@Composable
internal fun ResultCard.Shown.chartValue(): ChartValue {
    val numbering = LocalNumberingStyle.current
    return remember(this, numbering) {
        val c = currency
        val m = minor
        val spoken = if (c != null && m != null) AmountWords.spoken(Money(m, c), numbering) else text
        ChartValue(text, spoken, maskedAmount(c?.symbol.orEmpty()))
    }
}

/** An amount's size for a mark, never shown: its absolute value, 0 when it doesn't read back. */
internal val ResultCard.Shown.weight: Float get() = minor?.let { kotlin.math.abs(it).toFloat() } ?: 0f

internal const val CARD_SHARE_TAG = "result_card_share"

private const val PERCENT = 100f
private val COVERAGE_WIDTH = 36.dp
private val ICON = 20.dp
private val PILL_ICON = 14.dp

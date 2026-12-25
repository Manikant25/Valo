package com.manikant.valo.feature.home.impl.coverage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.home.CoverageSummary
import com.manikant.valo.core.data.home.UnexplainedItem
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.EmptyStateArt
import com.manikant.valo.core.designsystem.component.Meter
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.motion.RollingText
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.core.ui.money.color
import com.manikant.valo.feature.home.impl.Caption
import com.manikant.valo.feature.home.impl.HomePreviewData
import com.manikant.valo.feature.home.impl.R
import com.manikant.valo.feature.home.impl.displayName
import com.manikant.valo.feature.home.impl.moneyChannel

/**
 * H-03 Coverage and unexplained money (APP_SPEC §8.1): how much of the period's spending has a
 * record, and the cash, UPI Lite and wallets where money went in but nobody said what it bought.
 * Gaps are shown, never filled (PROJECT §6). Quick-assign and "Ignore, it's fine" come with
 * manual entry.
 */
@Composable
internal fun CoverageScreen(state: CoverageUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.coverage_title),
        onBack = onBack,
        modifier = modifier.testTag(COVERAGE_SCREEN_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
                .widthIn(max = MAX_CONTENT_WIDTH),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            when (state) {
                CoverageUiState.Loading -> repeat(2) { SkeletonCard(Modifier.fillMaxWidth().riseIn(it), lines = 3) }

                CoverageUiState.Empty -> EmptyState(
                    title = stringResource(R.string.home_empty_title),
                    body = stringResource(R.string.home_empty_body),
                    art = EmptyStateArt.ValoOnDisc,
                )

                is CoverageUiState.Ready -> CoverageContent(state.coverage)
            }
        }
    }
}

@Composable
private fun CoverageContent(coverage: CoverageSummary) {
    // Everything rises in, in reading order; the meter fills while the numbers roll (#211).
    ValoCard(Modifier.fillMaxWidth().riseIn(0)) {
        // The headline counts up with the meter; screen readers hear the final words.
        RollingText(
            text = stringResource(R.string.coverage_headline, coverage.percent),
            modifier = Modifier
                .padding(bottom = ValoTheme.spacing.xs)
                .semantics { heading() },
            style = ValoTheme.typography.titleMd,
            color = ValoTheme.colors.content.primary,
            rollIn = true,
        )
        Meter(
            fraction = coverage.percent / PERCENT,
            modifier = Modifier.padding(top = ValoTheme.spacing.md, bottom = ValoTheme.spacing.sm),
            color = ValoTheme.colors.status.positive,
            animateFill = true,
        )
        // A zero beside spending with no rate would read as nothing spent: those rows wait for a rate.
        val leftOut = coverage.notConverted.isNotEmpty()
        if (!(leftOut && coverage.spent.isZero)) AmountRow(stringResource(R.string.coverage_spent), coverage.spent)
        if (!(leftOut && coverage.unexplained.isZero)) {
            AmountRow(stringResource(R.string.coverage_unexplained), coverage.unexplained)
        }
        // H-03: amounts not converted for lack of an exchange rate, each in its own currency.
        coverage.notConverted.forEach { AmountRow(stringResource(R.string.coverage_not_converted), it) }
        if (coverage.notConverted.isNotEmpty()) {
            Caption(
                stringResource(R.string.coverage_not_converted_body, coverage.spent.currency.code),
                Modifier.padding(top = ValoTheme.spacing.xs),
            )
        }
    }
    if (coverage.unexplainedItems.isEmpty()) {
        // Nothing to list, but with spending left out for want of a rate it isn't all accounted for.
        if (coverage.notConverted.isNotEmpty()) return
        EmptyState(
            title = stringResource(R.string.coverage_none_title),
            body = stringResource(R.string.coverage_none_body),
            art = EmptyStateArt.ValoOnDisc,
        )
        return
    }
    Caption(stringResource(R.string.coverage_body), Modifier.riseIn(1))
    coverage.unexplainedItems.forEachIndexed { i, item -> UnexplainedCard(item, Modifier.riseIn(2 + i)) }
    if (!coverage.exact) {
        Caption(stringResource(R.string.coverage_estimate_body), Modifier.riseIn(2 + coverage.unexplainedItems.size))
    }
}

@Composable
private fun UnexplainedCard(item: UnexplainedItem, modifier: Modifier = Modifier) {
    ValoCard(
        modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {},
    ) {
        val channel = item.instrument.type.moneyChannel
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            Icon(
                painter = painterResource(channel.icon),
                contentDescription = null,
                tint = channel.color,
                modifier = Modifier.size(ICON_SIZE),
            )
            Text(
                text = item.instrument.displayName(),
                modifier = Modifier.weight(1f),
                style = ValoTheme.typography.titleSm,
                color = ValoTheme.colors.content.primary,
            )
            AmountText(amount = item.unexplained, style = ValoTheme.typography.amountLg, rolling = true)
        }
        Column(
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) {
            AmountRow(stringResource(R.string.coverage_loaded), item.loaded)
            AmountRow(stringResource(R.string.coverage_logged), item.logged)
            if (!item.exact) StatusPill(stringResource(R.string.coverage_estimate), StatusTone.Info)
        }
    }
}

@Composable
private fun AmountRow(label: String, amount: Money) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = ValoTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = ValoTheme.typography.bodyLg,
            color = ValoTheme.colors.content.secondary,
        )
        AmountText(amount = amount, rolling = true)
    }
}

internal const val COVERAGE_SCREEN_TAG = "home-coverage-screen"
private const val PERCENT = 100f
private val ICON_SIZE = 24.dp
private val MAX_CONTENT_WIDTH = 720.dp

internal class CoveragePreviewStates : PreviewParameterProvider<CoverageUiState> {
    override val values = sequenceOf(
        CoverageUiState.Ready(HomePreviewData.snapshot.period, HomePreviewData.snapshot.coverage),
        CoverageUiState.Ready(HomePreviewData.pastMonthSnapshot.period, HomePreviewData.pastMonthSnapshot.coverage),
        CoverageUiState.Loading,
        CoverageUiState.Ready(HomePreviewData.noRateSnapshot.period, HomePreviewData.noRateSnapshot.coverage),
    )
}

@ValoPreviews
@Composable
private fun CoverageScreenPreview(@PreviewParameter(CoveragePreviewStates::class) state: CoverageUiState) {
    ValoPreviewTheme { CoverageScreen(state = state, onBack = {}) }
}

package com.manikant.valo.feature.home.impl.trends

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.EmptyStateArt
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.TrendsView
import com.manikant.valo.feature.home.impl.R

/**
 * The Trends page, opened from Home's Trends card: the day's hot trend in words, the main chart
 * (this month's pace, or weekly and monthly spend) to drag along, what moved by category, when in
 * the week the money goes, the payees that changed most, and every trend with its own chart.
 * Everything comes from the ledger on the phone; amounts follow privacy mode.
 */
@Composable
internal fun TrendsScreen(state: TrendsUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.trends_title),
        onBack = onBack,
        modifier = modifier.testTag(TRENDS_SCREEN_TAG),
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
                TrendsUiState.Loading -> repeat(SKELETONS) {
                    SkeletonCard(Modifier.fillMaxWidth().riseIn(it), lines = SKELETON_LINES)
                }

                TrendsUiState.NotEnoughHistory -> EmptyState(
                    title = stringResource(R.string.trends_none_title),
                    body = stringResource(R.string.trends_none_body),
                    art = EmptyStateArt.ValoOnDisc,
                )

                is TrendsUiState.Ready -> TrendsContent(state.trends)
            }
        }
    }
}

@Composable
private fun TrendsContent(view: TrendsView) {
    Hero(view, Modifier.riseIn(index = 0))
    TrendsChartCard(view, Modifier.fillMaxWidth().riseIn(index = 1))
    CategoryMovers(view.categories, view.early, Modifier.fillMaxWidth().riseIn(index = 2))
    view.rhythm?.let { RhythmHeatmap(it, Modifier.fillMaxWidth().riseIn(index = 3)) }
    PayeeMovers(view.payees, view.early, Modifier.fillMaxWidth().riseIn(index = 4))
    AllTrends(view.trends, view.asOf, Modifier.fillMaxWidth().riseIn(index = 5))
    Text(
        text = stringResource(R.string.trends_footer),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ValoTheme.spacing.lg),
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.tertiary,
        textAlign = TextAlign.Center,
    )
}

/** The hot trend's headline and detail, or a quiet line when nothing stands out. */
@Composable
private fun Hero(view: TrendsView, modifier: Modifier = Modifier) {
    val hot = view.hot
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        val label = hot?.let { trendLabel(it, view.asOf, hot = true) }
        if (label != null) {
            Text(
                text = stringResource(R.string.trends_hot_today).uppercase(),
                style = ValoTheme.typography.labelSm,
                color = label.direction.colors().onContainer,
            )
        }
        Text(
            text = label?.headline ?: stringResource(R.string.trends_quiet_title),
            modifier = Modifier.semantics { heading() },
            style = ValoTheme.typography.headlineLg,
            color = ValoTheme.colors.content.primary,
        )
        Text(
            text = label?.detail ?: stringResource(R.string.trends_quiet_body),
            style = ValoTheme.typography.bodyLg,
            color = ValoTheme.colors.content.secondary,
        )
    }
}

internal const val TRENDS_SCREEN_TAG = "trends-screen"
private val MAX_CONTENT_WIDTH = 720.dp
private const val SKELETONS = 3
private const val SKELETON_LINES = 4

internal class TrendsScreenPreviewStates : PreviewParameterProvider<TrendsUiState> {
    override val values = sequenceOf(
        TrendsUiState.Ready(TrendsPreviewData.view),
        TrendsUiState.Ready(TrendsPreviewData.view.copy(trends = emptyList())),
        TrendsUiState.NotEnoughHistory,
    )
}

@ValoPreviews
@Composable
private fun TrendsScreenPreview(@PreviewParameter(TrendsScreenPreviewStates::class) state: TrendsUiState) {
    ValoPreviewTheme {
        TrendsScreen(state, onBack = {})
    }
}

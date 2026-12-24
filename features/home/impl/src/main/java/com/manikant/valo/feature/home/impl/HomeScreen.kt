package com.manikant.valo.feature.home.impl

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.data.home.HomeSnapshot
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.designsystem.character.LocalValoLandingSpot
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.character.valoLandingSpot
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.spotlight.spotlightTarget
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.api.TourTarget

/**
 * H-01 Home, the money map (APP_SPEC §8.1): this month's spending by channel and category, what
 * the cards and BNPL accounts are owed, what is really yours with safe to spend today, and the
 * coverage meter that opens H-03. Skeletons while the ledger is read; an empty state (with the
 * developer screens' entry in debug builds) before anything is captured.
 *
 * One column on phones; two from medium width (the Fold4's inner screen), never stretched wider.
 * The privacy eye in the top bar masks every amount through `LocalPrivacyMode`. Under the cards,
 * "Does a number look wrong?" saves a beta report ([onReportNumber]) without the amount.
 * The Really yours and Owed cards are the onboarding tour's targets ([TourTarget]).
 */
@Composable
internal fun HomeScreen(
    state: HomeUiState,
    theme: ThemePreference?,
    onThemeSelected: (ThemePreference) -> Unit,
    onOpenCoverage: () -> Unit,
    modifier: Modifier = Modifier,
    onReportNumber: (ReportSubject, NumberProblem) -> Unit = { _, _ -> },
    developerEntry: (@Composable () -> Unit)? = null,
) {
    // Time to full display: the money map, or the empty state, is on screen.
    ReportDrawnWhen { state !is HomeUiState.Loading }
    BoxWithConstraints(
        modifier = modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(HOME_TEST_TAG)
            .fillMaxSize(),
    ) {
        val twoColumns = maxWidth >= TWO_COLUMN_WIDTH
        val gap = ValoTheme.spacing.lg
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                // Under the shell's glass bars, clear of them at rest (#211).
                .padding(LocalBarsPadding.current)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            when (state) {
                HomeUiState.Loading -> Cards(twoColumns, first = { LoadingColumn(FIRST_COLUMN_LINES) }) {
                    LoadingColumn(SECOND_COLUMN_LINES)
                }

                HomeUiState.Empty -> EmptyState(
                    title = stringResource(R.string.home_empty_title),
                    body = stringResource(R.string.home_empty_body),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(HOME_EMPTY_TAG),
                )

                is HomeUiState.Ready -> ReadyCards(state, twoColumns, onOpenCoverage, onReportNumber)
            }
            if (state !is HomeUiState.Loading) {
                ThemeCard(theme = theme, onThemeSelected = onThemeSelected, modifier = Modifier.fillMaxWidth())
                developerEntry?.invoke()
            }
        }
    }
}

/** The money map: the period, then the cards in one or two columns. */
@Composable
private fun ReadyCards(
    state: HomeUiState.Ready,
    twoColumns: Boolean,
    onOpenCoverage: () -> Unit,
    onReportNumber: (ReportSubject, NumberProblem) -> Unit,
) {
    PeriodHeader(state.snapshot)
    Cards(
        twoColumns,
        first = {
            ReallyYoursCard(
                reallyYours = state.snapshot.reallyYours,
                safeToSpend = state.safeToSpend,
                asOfLabel = dayAndMonth(state.snapshot.period.endInclusive),
                modifier = Modifier
                    .fillMaxWidth()
                    .spotlightTarget(TourTarget.SafeToSpend),
            )
            SpentCard(state.snapshot, onOpenCoverage, Modifier.fillMaxWidth())
        },
    ) {
        OwedCard(
            state.snapshot.owed,
            Modifier
                .fillMaxWidth()
                .spotlightTarget(TourTarget.Owed),
        )
        CategoriesCard(state.snapshot.spent, Modifier.fillMaxWidth(), shareable = true)
    }
    HomeNumberReport(state, onReportNumber, Modifier.fillMaxWidth())
}

/** Two columns side by side, or the second under the first. */
@Composable
private fun Cards(
    twoColumns: Boolean,
    first: @Composable ColumnScope.() -> Unit,
    second: @Composable ColumnScope.() -> Unit,
) {
    val gap = ValoTheme.spacing.lg
    if (twoColumns) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap), content = first)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(gap), content = second)
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            first()
            second()
        }
    }
}

@Composable
private fun ColumnScope.LoadingColumn(lines: List<Int>) {
    lines.forEach { SkeletonCard(Modifier.fillMaxWidth(), lines = it) }
}

/** The Home header: Valo at companion size, where the splash's coin lands, and the period. */
@Composable
private fun PeriodHeader(snapshot: HomeSnapshot) {
    val month = monthName(snapshot.period.start)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        ValoCharacter(
            mood = ValoMood.Idle,
            size = ValoCharacterSize.Companion,
            modifier = Modifier.valoLandingSpot(LocalValoLandingSpot.current),
        )
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            Text(
                text = if (snapshot.isCurrentMonth) stringResource(R.string.home_period_current, month) else month,
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.headlineSm,
                color = ValoTheme.colors.brand.ink,
            )
            if (!snapshot.isCurrentMonth) Caption(stringResource(R.string.home_period_latest, month))
        }
    }
}

/** Temporary: Appearance moves to Settings (T-01) when that screen has it. */
@Composable
private fun ThemeCard(
    theme: ThemePreference?,
    onThemeSelected: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoCard(modifier) {
        Text(
            text = stringResource(R.string.home_theme_title),
            style = ValoTheme.typography.titleMd,
        )
        Spacer(Modifier.height(ValoTheme.spacing.md))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            THEME_OPTIONS.forEachIndexed { index, (option, label) ->
                SegmentedButton(
                    selected = option == theme,
                    onClick = { onThemeSelected(option) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = THEME_OPTIONS.size),
                ) {
                    Text(stringResource(label))
                }
            }
        }
    }
}

private val THEME_OPTIONS = listOf(
    ThemePreference.System to R.string.home_theme_system,
    ThemePreference.Light to R.string.home_theme_light,
    ThemePreference.Dark to R.string.home_theme_dark,
)

/** Used by :benchmarks to detect that Home is on screen. */
internal const val HOME_TEST_TAG = "home"
internal const val HOME_EMPTY_TAG = "home-empty"

/** Medium width (600 dp) and up: the Fold4's inner screen, tablets. */
private val TWO_COLUMN_WIDTH = 600.dp

/** Skeleton lines per card, shaped like the cards they stand in for. */
private val FIRST_COLUMN_LINES = listOf(4, 5)
private val SECOND_COLUMN_LINES = listOf(3, 4)

internal class HomePreviewStates : PreviewParameterProvider<HomeUiState> {
    override val values = sequenceOf(
        HomeUiState.Ready(HomePreviewData.snapshot, HomePreviewData.safeToSpendUnavailable),
        HomeUiState.Ready(HomePreviewData.pastMonthSnapshot, HomePreviewData.safeToSpendAvailable),
        HomeUiState.Loading,
        HomeUiState.Empty,
    )
}

@ValoPreviews
@Composable
private fun HomeScreenPreview(@PreviewParameter(HomePreviewStates::class) state: HomeUiState) {
    ValoPreviewTheme {
        HomeScreen(state = state, theme = ThemePreference.System, onThemeSelected = {}, onOpenCoverage = {})
    }
}

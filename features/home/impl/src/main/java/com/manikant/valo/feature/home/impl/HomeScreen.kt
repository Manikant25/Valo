package com.manikant.valo.feature.home.impl

import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.data.home.HomeSnapshot
import com.manikant.valo.core.designsystem.character.LocalValoLandingSpot
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.character.valoLandingSpot
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.EmptyStateArt
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.spotlight.spotlightTarget
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.home.impl.trends.TrendsCard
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
 * The Really yours and Owed cards are the onboarding tour's targets ([TourTarget]). Under Really
 * yours, the Trends card shows the day's hot trend when there is one ([onOpenTrends] opens the
 * Trends page).
 */
@Composable
internal fun HomeScreen(
    state: HomeUiState,
    onOpenCoverage: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMonthlyReview: (() -> Unit)? = null,
    onReportNumber: (ReportSubject, NumberProblem) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit = {},
    developerEntry: (@Composable () -> Unit)? = null,
    onAnswerOwnName: (String, Boolean) -> Unit = { _, _ -> },
    onOpenTrends: (() -> Unit)? = null,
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
                HomeUiState.Loading -> Cards(twoColumns, first = { LoadingColumn(FIRST_COLUMN_LINES, 0) }) {
                    LoadingColumn(SECOND_COLUMN_LINES, FIRST_COLUMN_LINES.size)
                }

                HomeUiState.Empty -> EmptyState(
                    title = stringResource(R.string.home_empty_title),
                    body = stringResource(R.string.home_empty_body),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(HOME_EMPTY_TAG),
                    art = EmptyStateArt.ValoOnDisc,
                )

                is HomeUiState.Ready -> ReadyCards(
                    state,
                    twoColumns,
                    onOpenCoverage,
                    onOpenMonthlyReview,
                    onReportNumber,
                    onOpenSettings,
                    onAnswerOwnName,
                    onOpenTrends,
                )
            }
            // The theme lives in Settings (T-01), not here (#243 QA-45).
            if (state !is HomeUiState.Loading) developerEntry?.invoke()
        }
    }
}

/**
 * The money map: the period, then the cards in one or two columns, rising in one after another
 * in reading order (#211).
 */
@Composable
private fun ReadyCards(
    state: HomeUiState.Ready,
    twoColumns: Boolean,
    onOpenCoverage: () -> Unit,
    onOpenMonthlyReview: (() -> Unit)?,
    onReportNumber: (ReportSubject, NumberProblem) -> Unit,
    onOpenSettings: () -> Unit,
    onAnswerOwnName: (String, Boolean) -> Unit,
    onOpenTrends: (() -> Unit)?,
) {
    PeriodHeader(state.snapshot, onOpenMonthlyReview)
    StillReading(state.stillReading)
    NoRateBanner(state, onOpenSettings)
    state.snapshot.ownNameQuestion?.let { OwnNameCard(it, onAnswerOwnName, Modifier.fillMaxWidth()) }
    Cards(
        twoColumns,
        first = {
            ReallyYoursCard(
                reallyYours = state.snapshot.reallyYours,
                safeToSpend = state.safeToSpend,
                asOfLabel = dayAndMonth(state.snapshot.period.endInclusive),
                modifier = Modifier
                    .fillMaxWidth()
                    .spotlightTarget(TourTarget.SafeToSpend)
                    .riseIn(index = 1),
            )
            state.snapshot.trends?.let { TrendsCard(it, onOpenTrends, Modifier.fillMaxWidth().riseIn(index = 2)) }
            SpentCard(state.snapshot, onOpenCoverage, Modifier.fillMaxWidth().riseIn(index = 3))
        },
    ) {
        OwedCard(
            state.snapshot.owed,
            Modifier
                .fillMaxWidth()
                .spotlightTarget(TourTarget.Owed)
                .riseIn(index = 4),
        )
        CategoriesCard(state.snapshot.spent, Modifier.fillMaxWidth().riseIn(index = 5), shareable = true)
    }
    HomeNumberReport(state, onReportNumber, Modifier.fillMaxWidth().riseIn(index = 6))
}

/**
 * While the on-device model reads what the templates couldn't, a quiet line says how many
 * messages are left, so figures that move meanwhile aren't a surprise (#243 QA-33). It goes when
 * the reading is done. Not a live region: the count changes every few seconds.
 */
@Composable
private fun StillReading(count: Int) {
    if (count <= 0) return
    Caption(
        text = pluralStringResource(R.plurals.home_still_reading, count, count),
        modifier = Modifier.testTag(STILL_READING_TAG),
    )
}

/**
 * H-01 "Needs you: amounts without an exchange rate": which currencies have no rate, and the way
 * to fix it. With daily rates off (the default) it offers to turn them on in Settings (T-12, the
 * switch with its explainer); with them on, the rate file doesn't cover those currencies yet.
 */
@Composable
private fun NoRateBanner(state: HomeUiState.Ready, onOpenSettings: () -> Unit) {
    val currencies = state.currenciesWithoutRate
    if (currencies.isEmpty()) return
    val home = state.snapshot.spent.total.currency.code
    val listed = currencies.joinToString(", ")
    Banner(
        title = stringResource(R.string.home_no_rate_title),
        message = if (state.dailyRatesOn) {
            stringResource(R.string.home_no_rate_on, listed)
        } else {
            stringResource(R.string.home_no_rate_off, listed, home)
        },
        tone = StatusTone.Info,
        modifier = Modifier.testTag(NO_RATE_BANNER_TAG),
        actionLabel = stringResource(R.string.home_no_rate_action).takeIf { !state.dailyRatesOn },
        onAction = onOpenSettings.takeIf { !state.dailyRatesOn },
    )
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
private fun ColumnScope.LoadingColumn(lines: List<Int>, firstIndex: Int) {
    lines.forEachIndexed { i, count -> SkeletonCard(Modifier.fillMaxWidth().riseIn(firstIndex + i), lines = count) }
}

/**
 * The Home header: Valo at companion size, where the splash's coin lands, the period in the
 * primary text colour (#211: brand ink is for marks, not headings), and the link to last month's
 * review (H-04) when [onOpenMonthlyReview] is given.
 */
@Composable
private fun PeriodHeader(snapshot: HomeSnapshot, onOpenMonthlyReview: (() -> Unit)?) {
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
                color = ValoTheme.colors.content.primary,
            )
            if (!snapshot.isCurrentMonth) Caption(stringResource(R.string.home_period_latest, month))
            onOpenMonthlyReview?.let { open ->
                // Like the coverage meter: a quiet row that opens a screen, a full touch target tall.
                Box(
                    modifier = Modifier
                        .heightIn(min = ValoTheme.spacing.minTouchTarget)
                        .clickable(role = Role.Button, onClick = open),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = stringResource(R.string.review_open),
                        style = ValoTheme.typography.labelLg,
                        color = ValoTheme.colors.accent.primary,
                    )
                }
            }
        }
    }
}

/** Used by :benchmarks to detect that Home is on screen. */
internal const val HOME_TEST_TAG = "home"
internal const val HOME_EMPTY_TAG = "home-empty"
internal const val STILL_READING_TAG = "home-still-reading"
internal const val NO_RATE_BANNER_TAG = "home-no-rate"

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
        // A euro home currency over rupees, daily rates off: nothing converts (#243 QA-06).
        HomeUiState.Ready(HomePreviewData.noRateSnapshot, HomePreviewData.safeToSpendIncomplete),
        // A rupee home with some dirhams the daily rates don't cover (#243 QA-29).
        HomeUiState.Ready(
            HomePreviewData.partlyConvertedSnapshot,
            HomePreviewData.safeToSpendPartlyConverted,
            dailyRatesOn = true,
        ),
    )
}

@ValoPreviews
@Composable
private fun HomeScreenPreview(@PreviewParameter(HomePreviewStates::class) state: HomeUiState) {
    ValoPreviewTheme {
        HomeScreen(state = state, onOpenCoverage = {})
    }
}

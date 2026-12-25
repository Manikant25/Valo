package com.manikant.valo.feature.home.impl.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.AmountText
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.review.FactTone
import com.manikant.valo.domain.review.ReviewFact
import com.manikant.valo.feature.home.impl.Caption
import com.manikant.valo.feature.home.impl.R

/**
 * H-04 Monthly review (APP_SPEC §8.1): last month in a few facts, with Valo's paragraph about them
 * on top. The paragraph is the model's rewrite when it passed the grounding check, the facts'
 * own sentences otherwise (and while the model writes); the cards under it are the facts as the
 * engines worked them out. Cards rise in one after another; the screen has no actions, so no
 * haptics. In privacy mode every amount, in the cards and the paragraph, shows masked.
 */
@Composable
internal fun MonthlyReviewScreen(state: MonthlyReviewUiState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.review_title),
        onBack = onBack,
        modifier = modifier.testTag(REVIEW_SCREEN_TAG),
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
                MonthlyReviewUiState.Loading -> repeat(LOADING_CARDS) {
                    SkeletonCard(Modifier.fillMaxWidth(), lines = 3)
                }

                is MonthlyReviewUiState.Empty -> EmptyState(
                    title = stringResource(R.string.review_empty_title, state.month),
                    body = stringResource(R.string.review_empty_body),
                    modifier = Modifier.fillMaxWidth(),
                )

                is MonthlyReviewUiState.Ready -> ReviewContent(state)
            }
        }
    }
}

@Composable
private fun ReviewContent(state: MonthlyReviewUiState.Ready) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        Text(
            text = state.month,
            modifier = Modifier.semantics { heading() },
            style = ValoTheme.typography.headlineSm,
            color = ValoTheme.colors.brand.ink,
        )
        Caption(stringResource(R.string.review_subtitle))
    }
    ParagraphCard(state, Modifier.fillMaxWidth().riseIn(0))
    Text(
        text = stringResource(R.string.review_facts),
        modifier = Modifier.semantics { heading() },
        style = ValoTheme.typography.titleSm,
        color = ValoTheme.colors.content.secondary,
    )
    state.facts.forEachIndexed { index, fact ->
        FactCard(fact, Modifier.fillMaxWidth().riseIn(index + 1))
    }
}

@Composable
private fun ParagraphCard(state: MonthlyReviewUiState.Ready, modifier: Modifier = Modifier) {
    ValoCard(modifier) {
        Text(
            text = masked(state.paragraph),
            // The model's paragraph replaces the template when it is ready: say it again.
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = ValoTheme.typography.bodyLg,
            color = ValoTheme.colors.content.primary,
        )
        Caption(
            text = stringResource(
                when {
                    state.writing -> R.string.review_writing
                    state.byValo -> R.string.review_by_valo
                    else -> R.string.review_from_facts
                },
            ),
            modifier = Modifier.padding(top = ValoTheme.spacing.md),
        )
    }
}

@Composable
private fun FactCard(fact: ReviewFact, modifier: Modifier = Modifier) {
    ValoCard(modifier.semantics(mergeDescendants = true) {}) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
            ) {
                Text(
                    text = fact.title,
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = ValoTheme.typography.titleMd,
                    color = ValoTheme.colors.content.primary,
                )
                fact.pill?.let { StatusPill(masked(it), fact.tone.statusTone) }
            }
            Figure(fact.headline, ValoTheme.typography.amountLg, ValoTheme.typography.headlineSm)
            Caption(masked(fact.caption))
            if (fact.lines.isNotEmpty()) {
                Column {
                    fact.lines.forEachIndexed { i, line ->
                        if (i > 0) HorizontalDivider(color = ValoTheme.colors.border.subtle)
                        Row(
                            modifier = Modifier.padding(vertical = ValoTheme.spacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = line.label,
                                modifier = Modifier.weight(1f).padding(end = ValoTheme.spacing.sm),
                                style = ValoTheme.typography.bodyMd,
                                color = ValoTheme.colors.content.primary,
                            )
                            Figure(line.value, ValoTheme.typography.amountSm, ValoTheme.typography.bodyMd)
                        }
                    }
                }
            }
        }
    }
}

/** An amount through [AmountText] (masked in privacy mode, tabular figures); any other text as is. */
@Composable
private fun Figure(text: String, amountStyle: TextStyle, textStyle: TextStyle) {
    val symbol = AMOUNT.find(text)?.groupValues?.get(1)
    if (symbol != null && AMOUNT.matches(text)) {
        AmountText(text = text, spokenText = text, maskedText = maskedAmount(symbol), style = amountStyle)
    } else {
        Text(text = masked(text), style = textStyle, color = ValoTheme.colors.content.primary)
    }
}

/** [text] with every amount in it masked while privacy mode is on. */
@Composable
private fun masked(text: String): String =
    if (LocalPrivacyMode.current) AMOUNT_IN_TEXT.replace(text) { maskedAmount(it.groupValues[1]) } else text

private val FactTone.statusTone: StatusTone
    get() = when (this) {
        FactTone.GOOD -> StatusTone.Positive
        FactTone.WATCH -> StatusTone.Caution
        FactTone.NOTE -> StatusTone.Info
    }

/** An amount as MoneyFormat writes it: an optional minus, a currency symbol, digits and separators. */
private const val AMOUNT_PATTERN = """−?(\p{Sc})[\d,.]*\d"""
private val AMOUNT = Regex("""$AMOUNT_PATTERN(?: a day)?""")
private val AMOUNT_IN_TEXT = Regex(AMOUNT_PATTERN)

internal const val REVIEW_SCREEN_TAG = "monthly-review"
private const val LOADING_CARDS = 3
private val MAX_CONTENT_WIDTH = 720.dp

internal class MonthlyReviewPreviewStates : PreviewParameterProvider<MonthlyReviewUiState> {
    override val values = sequenceOf(
        MonthlyReviewPreviewData.byValo,
        MonthlyReviewPreviewData.writing,
        MonthlyReviewUiState.Empty("November"),
    )
}

@ValoPreviews
@Composable
private fun MonthlyReviewScreenPreview(
    @PreviewParameter(MonthlyReviewPreviewStates::class) state: MonthlyReviewUiState,
) {
    ValoPreviewTheme {
        MonthlyReviewScreen(state = state, onBack = {})
    }
}

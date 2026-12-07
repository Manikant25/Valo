package com.manikant.valo.core.ui.money

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.common.money.IndianAmountWords
import com.manikant.valo.core.common.money.IndianMoneyFormat
import com.manikant.valo.core.common.money.Paise
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.R
import com.manikant.valo.core.designsystem.component.AmountText as FormattedAmountText

/**
 * Shows [amount] by APP_SPEC §10.8: Indian grouping, paise only when non-zero, optional [compact]
 * lakh and crore, the sign and colour for its [kind], tabular figures and privacy-mode masking.
 * Screen readers hear it in words ("minus rupees four hundred fifty").
 *
 * Colours come from the `money.*` roles only: debit is `money.debit` (never red), credit
 * `money.credit`, a transfer `money.transfer` with "(not counted)". [AmountKind.Neutral] uses the
 * surrounding content colour.
 */
@Composable
fun AmountText(
    amount: Paise,
    modifier: Modifier = Modifier,
    kind: AmountKind = AmountKind.Neutral,
    compact: Boolean = false,
    style: TextStyle = ValoTheme.typography.amountMd,
    color: Color = kind.color(),
    hidden: Boolean = LocalPrivacyMode.current,
) {
    val formatted = remember(amount, kind, compact) { IndianMoneyFormat.format(amount, kind, compact) }
    val words = remember(amount) { IndianAmountWords.spoken(amount) }
    val text = if (kind == AmountKind.Transfer) {
        "$formatted ${stringResource(R.string.amount_not_counted)}"
    } else {
        formatted
    }
    val spoken = when {
        kind == AmountKind.Transfer -> stringResource(R.string.amount_spoken_transfer, words)
        amount.isZero || (kind == AmountKind.Neutral && !amount.isNegative) -> words
        kind == AmountKind.Credit -> stringResource(R.string.amount_spoken_plus, words)
        else -> stringResource(R.string.amount_spoken_minus, words)
    }
    FormattedAmountText(
        text = text,
        spokenText = spoken,
        maskedText = maskedAmount(IndianMoneyFormat.RUPEE),
        modifier = modifier,
        color = color,
        style = style,
        hidden = hidden,
    )
}

/** [Color.Unspecified] lets `Text` use the surrounding content colour. */
@Composable
@ReadOnlyComposable
private fun AmountKind.color(): Color = when (this) {
    AmountKind.Debit -> ValoTheme.colors.money.debit
    AmountKind.Credit -> ValoTheme.colors.money.credit
    AmountKind.Transfer -> ValoTheme.colors.money.transfer
    AmountKind.Neutral -> Color.Unspecified
}

/** One preview per state, each in light, dark, Hindi and large font. */
internal data class AmountTextPreviewState(
    val amount: Paise,
    val kind: AmountKind = AmountKind.Neutral,
    val compact: Boolean = false,
    val hidden: Boolean = false,
)

internal class AmountTextPreviewStates : PreviewParameterProvider<AmountTextPreviewState> {
    override val values = sequenceOf(
        AmountTextPreviewState(Paise.ofRupees(46_800)),
        AmountTextPreviewState(Paise.ofRupees(-1_200)),
        AmountTextPreviewState(Paise(148_050)),
        AmountTextPreviewState(Paise.ofRupees(450), AmountKind.Debit),
        AmountTextPreviewState(Paise.ofRupees(2_000), AmountKind.Credit),
        AmountTextPreviewState(Paise.ofRupees(10_000), AmountKind.Transfer),
        AmountTextPreviewState(Paise.ofRupees(150_000), compact = true),
        AmountTextPreviewState(Paise.ofRupees(23_000_000), AmountKind.Debit, compact = true),
        AmountTextPreviewState(Paise.ofRupees(2_000), AmountKind.Credit, hidden = true),
    )
}

@ValoPreviews
@Composable
private fun AmountTextPreview(@PreviewParameter(AmountTextPreviewStates::class) state: AmountTextPreviewState) {
    ValoPreviewTheme {
        CompositionLocalProvider(LocalPrivacyMode provides state.hidden) {
            AmountText(
                amount = state.amount,
                kind = state.kind,
                compact = state.compact,
                modifier = Modifier.padding(ValoTheme.spacing.lg),
            )
        }
    }
}

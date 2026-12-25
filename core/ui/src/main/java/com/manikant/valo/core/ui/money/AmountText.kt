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
import com.manikant.valo.core.common.money.AmountWords
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.R
import com.manikant.valo.core.designsystem.component.AmountText as FormattedAmountText

/**
 * Shows [amount] by APP_SPEC §10.8: digits grouped by [numbering], minor units only when
 * non-zero, optional [compact] units (L and Cr, or K, M and B), the sign and colour for its
 * [kind], tabular figures and privacy-mode masking. Screen readers hear it in words in the same
 * numbering ("minus rupees four hundred fifty").
 *
 * Colours come from the `money.*` roles only: debit is `money.debit` (never red), credit
 * `money.credit`, a transfer `money.transfer` with "(not counted)". [AmountKind.Neutral] uses the
 * surrounding content colour.
 *
 * With [rolling], the amount rolls in from zero when it first shows and rolls to a new value
 * when it changes (#211); masked amounts never roll.
 */
@Composable
fun AmountText(
    amount: Money,
    modifier: Modifier = Modifier,
    kind: AmountKind = AmountKind.Neutral,
    compact: Boolean = false,
    style: TextStyle = ValoTheme.typography.amountMd,
    color: Color = kind.color(),
    hidden: Boolean = LocalPrivacyMode.current,
    numbering: NumberingStyle = LocalNumberingStyle.current,
    rolling: Boolean = false,
) {
    val formatted = remember(amount, kind, compact, numbering) { MoneyFormat.format(amount, numbering, kind, compact) }
    val words = remember(amount, numbering) { AmountWords.spoken(amount, numbering) }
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
        maskedText = maskedAmount(amount.currency.symbol),
        modifier = modifier,
        color = color,
        style = style,
        hidden = hidden,
        rolling = rolling,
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
    val amount: Money,
    val kind: AmountKind = AmountKind.Neutral,
    val compact: Boolean = false,
    val hidden: Boolean = false,
    val numbering: NumberingStyle = NumberingStyle.Indian,
)

internal class AmountTextPreviewStates : PreviewParameterProvider<AmountTextPreviewState> {
    override val values = sequenceOf(
        AmountTextPreviewState(Money.ofMajor(46_800, Currency.INR)),
        AmountTextPreviewState(Money.ofMajor(-1_200, Currency.INR)),
        AmountTextPreviewState(Money(148_050, Currency.INR)),
        AmountTextPreviewState(Money.ofMajor(450, Currency.INR), AmountKind.Debit),
        AmountTextPreviewState(Money.ofMajor(2_000, Currency.INR), AmountKind.Credit),
        AmountTextPreviewState(Money.ofMajor(10_000, Currency.INR), AmountKind.Transfer),
        AmountTextPreviewState(Money.ofMajor(150_000, Currency.INR), compact = true),
        AmountTextPreviewState(Money.ofMajor(23_000_000, Currency.INR), AmountKind.Debit, compact = true),
        AmountTextPreviewState(Money.ofMajor(2_000, Currency.INR), AmountKind.Credit, hidden = true),
        AmountTextPreviewState(Money.ofMajor(1_500_000, Currency.INR), numbering = NumberingStyle.International),
        AmountTextPreviewState(
            Money.ofMajor(2_300_000, Currency.INR),
            AmountKind.Debit,
            compact = true,
            numbering = NumberingStyle.International,
        ),
        AmountTextPreviewState(
            Money(1_000_050, Currency.INR),
            AmountKind.Transfer,
            numbering = NumberingStyle.International,
        ),
    )
}

@ValoPreviews
@Composable
private fun AmountTextPreview(@PreviewParameter(AmountTextPreviewStates::class) state: AmountTextPreviewState) {
    ValoPreviewTheme {
        CompositionLocalProvider(
            LocalPrivacyMode provides state.hidden,
            LocalNumberingStyle provides state.numbering,
        ) {
            AmountText(
                amount = state.amount,
                kind = state.kind,
                compact = state.compact,
                modifier = Modifier.padding(ValoTheme.spacing.lg),
            )
        }
    }
}

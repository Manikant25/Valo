package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.common.money.AmountWords
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.AmountText
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.Meter
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.core.ui.money.color

// The pieces the result cards are built from: headers, bar lines, amounts and coverage.

@Composable
internal fun AmountLine(label: String, amount: ResultCard.Shown, strong: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            modifier = Modifier.weight(1f),
            style = if (strong) ValoTheme.typography.titleSm else ValoTheme.typography.bodyMd,
            color = if (strong) ValoTheme.colors.content.primary else ValoTheme.colors.content.secondary,
        )
        ShownAmount(amount, ValoTheme.typography.amountMd)
    }
}

@Composable
internal fun Coverage(percent: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs)) {
        Meter(percent / PERCENT, color = ValoTheme.colors.status.positive, thickness = ValoTheme.spacing.xs)
        Caption(stringResource(R.string.assistant_coverage, percent))
    }
}

@Composable
internal fun Caption(text: String) {
    Text(text, style = ValoTheme.typography.caption, color = ValoTheme.colors.content.secondary)
}

/**
 * An amount exactly as the tool wrote it, masked in privacy mode and spoken in words. The words
 * need the amount as a number; if it doesn't read back, screen readers hear the text itself.
 */
@Composable
internal fun ShownAmount(
    shown: ResultCard.Shown,
    style: TextStyle,
    color: Color = Color.Unspecified,
    rolling: Boolean = false,
    // What shows while the figure rolls in; screen readers always hear the amount itself.
    displayText: String = shown.text,
) {
    val numbering = LocalNumberingStyle.current
    val spoken = remember(shown, numbering) {
        val currency = shown.currency
        val minor = shown.minor
        if (currency != null && minor != null) AmountWords.spoken(Money(minor, currency), numbering) else shown.text
    }
    AmountText(
        text = displayText,
        spokenText = spoken,
        maskedText = maskedAmount(shown.currency?.symbol.orEmpty()),
        style = style,
        color = color,
        rolling = rolling,
    )
}

/**
 * The amount inside a sentence ("From ₹10,230 spent…"): masked in privacy mode, like every
 * [ShownAmount], so a caption or pill never gives away a hidden figure (nor a shared picture, D-05).
 */
@Composable
internal fun ResultCard.Shown.inSentence(): String =
    if (LocalPrivacyMode.current) maskedAmount(currency?.symbol.orEmpty()) else text

/**
 * A line of a list card: [title] and an optional [subtitle] on the left, the [amount] on the
 * right with an optional [badge] under it.
 */
@Composable
internal fun DetailLine(
    title: String,
    amount: ResultCard.Shown,
    subtitle: String? = null,
    amountColor: Color = Color.Unspecified,
    badge: (@Composable () -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = ValoTheme.spacing.sm)) {
            Text(title, style = ValoTheme.typography.titleSm, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Caption(it) }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs)) {
            ShownAmount(amount, ValoTheme.typography.amountMd, amountColor)
            badge?.invoke()
        }
    }
}

/** "And N more", under a list the tool cut short. */
@Composable
internal fun MoreLine(more: Int) {
    if (more > 0) Caption(pluralStringResource(R.plurals.assistant_card_more, more, more))
}

private const val PERCENT = 100f

/**
 * A comparison's change ("₹10,253 less (14%)") with its amount taken out, for privacy mode and
 * shared pictures: "14% less", or just "less" without a percentage. Null when it doesn't read as
 * the tool's wording, so nothing unknown is shown.
 */
internal fun maskedChange(change: String): String? {
    if (change == SAME_CHANGE) return change
    return CHANGE_TEXT.matchEntire(change)?.destructured?.let { (word, percent) ->
        if (percent.isEmpty()) word else "$percent% $word"
    }
}

private const val SAME_CHANGE = "the same"
private val CHANGE_TEXT = Regex("""\S.* (less|more)(?: \((\d+)%\))?""")

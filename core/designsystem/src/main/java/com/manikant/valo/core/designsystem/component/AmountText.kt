package com.manikant.valo.core.designsystem.component

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import com.manikant.valo.core.designsystem.R
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.haptics.ValoHaptics
import com.manikant.valo.core.designsystem.motion.RollingText
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.theme.withTabularFigures

/**
 * Privacy mode (T-04): every [AmountText] below shows "₹ ••••" (or its own currency symbol) until
 * press-and-hold. `:app`
 * provides it from the stored setting; screen sharing will turn it on too (APP_SPEC §10.8).
 */
val LocalPrivacyMode = compositionLocalOf { false }

/**
 * What a masked amount shows: the currency symbol and four dots, the same for every amount in
 * that currency, so nothing about its size or sign leaks.
 */
fun maskedAmount(currencySymbol: String): String = "$currencySymbol ••••"

/**
 * An already formatted amount (APP_SPEC §10.7). The design system knows nothing about money types:
 * `:core:ui` formats `Money` and passes [text], [spokenText] and [maskedText] here. This handles the visual rules:
 * tabular figures, a single line, and privacy-mode masking.
 *
 * While [hidden], the amount shows as [maskedText] in a neutral colour (a credit's colour would
 * give its direction away). Pressing and holding for the long-press timeout reveals it until
 * release, with the reveal haptic. Screen readers hear "Amount hidden" with a "Show amount"
 * action that toggles it. Masking stays a text swap: nothing about the hidden value is drawn.
 *
 * With [rolling], the amount rolls in from zero when it first shows, and a change of [text] rolls
 * the changed digits into place ([RollingText]) instead of swapping them; what it shows at rest
 * is the same. Masked amounts never roll (nor does an amount revealed by press-and-hold), and
 * under reduced motion the value just appears.
 */
@Composable
fun AmountText(
    text: String,
    spokenText: String,
    maskedText: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = ValoTheme.typography.amountMd,
    hidden: Boolean = LocalPrivacyMode.current,
    rolling: Boolean = false,
) {
    val revealed = remember(hidden) { mutableStateOf(false) }
    val masked = hidden && !revealed.value
    val hiddenDescription = stringResource(R.string.amount_hidden)
    val revealLabel = stringResource(R.string.amount_reveal)
    val haptics = LocalValoHaptics.current
    val amountModifier = modifier
        .then(if (hidden) Modifier.pressAndHoldToReveal(revealed, haptics) else Modifier)
        .semantics {
            contentDescription = if (masked) hiddenDescription else spokenText
            if (hidden) {
                onLongClick(label = revealLabel) {
                    revealed.value = !revealed.value
                    true
                }
            }
        }
    if (rolling && !masked) {
        RollingText(
            text = text,
            modifier = amountModifier,
            style = style.withTabularFigures(),
            color = color,
            rollIn = !hidden,
        )
        return
    }
    Text(
        text = if (masked) maskedText else text,
        modifier = amountModifier,
        color = if (masked) ValoTheme.colors.content.secondary else color,
        style = style.withTabularFigures(),
        maxLines = 1,
        softWrap = false,
    )
}

/**
 * Sets [revealed] while a press is held past the long-press timeout. A quick tap does nothing, so
 * scrolling a list or tapping a row never flashes amounts. Doesn't consume events, so a parent's
 * click and scroll still work. The reveal plays [ValoHapticEvent.Reveal] once.
 */
private fun Modifier.pressAndHoldToReveal(revealed: MutableState<Boolean>, haptics: ValoHaptics): Modifier =
    pointerInput(revealed, haptics) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            val endedEarly = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                waitForUpOrCancellation()
                true
            } ?: false
            if (!endedEarly) {
                revealed.value = true
                haptics.perform(ValoHapticEvent.Reveal)
                try {
                    waitForUpOrCancellation()
                } finally {
                    revealed.value = false
                }
            }
        }
    }

@ValoPreviews
@Composable
private fun AmountTextPreview() {
    ValoPreviewTheme {
        Column(
            modifier = Modifier.padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            AmountText(
                text = "₹46,800",
                spokenText = "",
                maskedText = maskedAmount("₹"),
                style = ValoTheme.typography.amountLg,
            )
            AmountText(
                text = "+₹2,000",
                spokenText = "",
                maskedText = maskedAmount("₹"),
                color = ValoTheme.colors.money.credit,
            )
            AmountText(
                text = "+₹2,000",
                spokenText = "",
                maskedText = maskedAmount("₹"),
                color = ValoTheme.colors.money.credit,
                hidden = true,
            )
        }
    }
}

@ValoPreviews
@Composable
private fun AmountTextPrivacyModePreview() {
    ValoPreviewTheme {
        CompositionLocalProvider(LocalPrivacyMode provides true) {
            AmountText(
                text = "₹46,800",
                spokenText = "",
                maskedText = maskedAmount("₹"),
                modifier = Modifier.padding(ValoTheme.spacing.lg),
                style = ValoTheme.typography.amountLg,
            )
        }
    }
}

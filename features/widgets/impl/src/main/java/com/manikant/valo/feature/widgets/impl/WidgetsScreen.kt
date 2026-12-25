package com.manikant.valo.feature.widgets.impl

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.pressScale
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * W-01's options (APP_SPEC §8.8): when the safe-to-spend widget hides its amount (app lock and
 * privacy mode hide it whatever is picked, as the notes under the choice say). Opens from the
 * app and from the widget's own settings on the home screen. [hideAmounts] is `null` until read.
 */
@Composable
internal fun WidgetsScreen(
    hideAmounts: HideAmounts?,
    onHideAmountsSelected: (HideAmounts) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.widgets_title),
        onBack = onBack,
        modifier = modifier.testTag(WIDGETS_TEST_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            Text(
                text = stringResource(R.string.widgets_intro),
                modifier = Modifier.riseIn(0),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
            val haptics = LocalValoHaptics.current
            ValoCard(Modifier.riseIn(1)) {
                Text(text = stringResource(R.string.widgets_hide_title), style = ValoTheme.typography.titleMd)
                Column(Modifier.selectableGroup()) {
                    HIDE_OPTIONS.forEach { (option, label) ->
                        HideOption(
                            label = stringResource(label),
                            selected = option == hideAmounts,
                            onSelect = {
                                // A selection: the tick, only when it changes.
                                if (option != hideAmounts) haptics.perform(ValoHapticEvent.Tick)
                                onHideAmountsSelected(option)
                            },
                            modifier = Modifier.testTag(hideOptionTag(option)),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                    Text(
                        text = stringResource(R.string.widgets_hide_privacy_note),
                        style = ValoTheme.typography.caption,
                        color = ValoTheme.colors.content.tertiary,
                    )
                    Text(
                        text = stringResource(R.string.widgets_hide_app_lock_note),
                        style = ValoTheme.typography.caption,
                        color = ValoTheme.colors.content.tertiary,
                    )
                }
            }
        }
    }
}

@Composable
private fun HideOption(label: String, selected: Boolean, onSelect: () -> Unit, modifier: Modifier = Modifier) {
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressScale(interactionSource, OPTION_PRESSED_SCALE)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onSelect,
                role = Role.RadioButton,
            )
            .padding(vertical = ValoTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        // The row handles the click, so screen readers hear one radio button with its label. The
        // ring is bronze when picked, and the dot grows in as Material's radio does.
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = ValoTheme.colors.accent.primary,
                unselectedColor = ValoTheme.colors.border.strong,
            ),
        )
        Text(text = label, style = ValoTheme.typography.bodyMd, color = ValoTheme.colors.content.primary)
    }
}

/** A row gives a little under a finger, like Home's cards. */
private const val OPTION_PRESSED_SCALE = 0.98f

private val HIDE_OPTIONS = listOf(
    HideAmounts.WhenLocked to R.string.widgets_hide_when_locked,
    HideAmounts.Always to R.string.widgets_hide_always,
    HideAmounts.Never to R.string.widgets_hide_never,
)

/** Lets UI tests find the screen. */
const val WIDGETS_TEST_TAG = "widgets"

internal fun hideOptionTag(option: HideAmounts) = "widgets-hide-${option.storageKey}"

internal class WidgetsPreviewStates : PreviewParameterProvider<HideAmounts?> {
    override val values = sequenceOf(HideAmounts.WhenLocked, HideAmounts.Always, null)
}

@ValoPreviews
@Composable
private fun WidgetsScreenPreview(@PreviewParameter(WidgetsPreviewStates::class) hideAmounts: HideAmounts?) {
    ValoPreviewTheme { WidgetsScreen(hideAmounts = hideAmounts, onHideAmountsSelected = {}, onBack = {}) }
}

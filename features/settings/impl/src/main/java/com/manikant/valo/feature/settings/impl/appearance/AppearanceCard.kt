package com.manikant.valo.feature.settings.impl.appearance

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.settings.impl.R
import org.koin.compose.viewmodel.koinViewModel

/** T-01's Appearance section, on its ViewModel. */
@Composable
internal fun AppearanceEntry(modifier: Modifier = Modifier, viewModel: AppearanceViewModel = koinViewModel()) {
    val theme by viewModel.theme.collectAsStateWithLifecycle()
    AppearanceCard(theme = theme, onThemeSelected = viewModel::onThemeSelected, modifier = modifier)
}

/**
 * Appearance: follow the system, or always light or dark (#243 QA-45: this lived on Home until
 * Settings had it). Nothing is selected until the stored choice is read ([theme] `null`).
 */
@Composable
internal fun AppearanceCard(
    theme: ThemePreference?,
    onThemeSelected: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalValoHaptics.current
    ValoCard(modifier.fillMaxWidth().testTag(SETTINGS_APPEARANCE_TAG)) {
        Text(stringResource(R.string.settings_appearance_title), style = ValoTheme.typography.titleMd)
        Spacer(Modifier.height(ValoTheme.spacing.lg))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            THEME_OPTIONS.forEachIndexed { index, (option, label) ->
                SegmentedButton(
                    selected = option == theme,
                    onClick = {
                        // A selection: the tick, only when it changes.
                        if (option != theme) haptics.perform(ValoHapticEvent.Tick)
                        onThemeSelected(option)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = THEME_OPTIONS.size),
                ) {
                    Text(stringResource(label))
                }
            }
        }
    }
}

private val THEME_OPTIONS = listOf(
    ThemePreference.System to R.string.settings_appearance_system,
    ThemePreference.Light to R.string.settings_appearance_light,
    ThemePreference.Dark to R.string.settings_appearance_dark,
)

/** The Appearance card. */
internal const val SETTINGS_APPEARANCE_TAG = "settings_appearance"

@ValoPreviews
@Composable
private fun AppearanceCardPreview() {
    ValoPreviewTheme {
        AppearanceCard(theme = ThemePreference.System, onThemeSelected = {})
    }
}

package com.manikant.valo.feature.settings.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.settings.impl.appearance.AppearanceCard
import com.manikant.valo.feature.settings.impl.data.YourDataEntry

/**
 * T-01 Settings (APP_SPEC §8.7): only the sections that exist, no placeholder (#243 QA-44). `:app`
 * passes [onOpenBrain] (T-05 Valo's brain), [onOpenDataSources] (C-04 Data sources),
 * [onOpenYourData] (T-07 Your data), [dailyRatesSection] (T-12's daily exchange rates),
 * [appearanceSection] (the theme, which moved here from Home, QA-45), [securitySection]
 * (T-04 Security, from the lock feature) and [onOpenFeedback] (beta Send feedback). Debug builds pass
 * [developerEntry], the card that opens T-11 Developer; release builds have neither the card nor
 * its text.
 */
@Composable
internal fun SettingsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenBrain: (() -> Unit)? = null,
    onOpenDataSources: (() -> Unit)? = null,
    onOpenYourData: (() -> Unit)? = null,
    onOpenRegion: (() -> Unit)? = null,
    dailyRatesSection: (@Composable () -> Unit)? = null,
    appearanceSection: (@Composable () -> Unit)? = null,
    securitySection: (@Composable () -> Unit)? = null,
    onOpenFeedback: (() -> Unit)? = null,
    developerEntry: (@Composable () -> Unit)? = null,
) {
    ValoScaffold(
        title = stringResource(R.string.settings_title),
        onBack = onBack,
        modifier = modifier.testTag(SETTINGS_TEST_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(top = ValoTheme.spacing.sm, bottom = ValoTheme.spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            // The cards rise in one after another, in the order they are listed.
            var next = 1
            if (onOpenBrain != null) {
                BrainEntry(onOpenBrain, Modifier.riseIn(next++).padding(horizontal = ValoTheme.spacing.gutter))
            }
            if (onOpenDataSources != null) {
                DataSourcesEntry(
                    onOpenDataSources,
                    Modifier
                        .riseIn(next++)
                        .padding(horizontal = ValoTheme.spacing.gutter),
                )
            }
            if (onOpenYourData != null) {
                YourDataEntry(
                    onOpen = onOpenYourData,
                    modifier = Modifier
                        .riseIn(next++)
                        .padding(horizontal = ValoTheme.spacing.gutter),
                )
            }
            if (onOpenRegion != null) {
                RegionEntry(onOpenRegion, Modifier.riseIn(next++).padding(horizontal = ValoTheme.spacing.gutter))
            }
            if (dailyRatesSection != null) {
                Box(Modifier.riseIn(next++).padding(horizontal = ValoTheme.spacing.gutter)) { dailyRatesSection() }
            }
            if (appearanceSection != null) {
                Box(Modifier.riseIn(next++).padding(horizontal = ValoTheme.spacing.gutter)) { appearanceSection() }
            }
            if (securitySection != null) {
                Box(Modifier.riseIn(next++).padding(horizontal = ValoTheme.spacing.gutter)) { securitySection() }
            }
            if (onOpenFeedback != null) {
                FeedbackEntry(
                    onOpenFeedback,
                    Modifier
                        .riseIn(next++)
                        .padding(horizontal = ValoTheme.spacing.gutter),
                )
            }
            if (developerEntry != null) {
                Box(Modifier.riseIn(next).padding(horizontal = ValoTheme.spacing.gutter)) { developerEntry() }
            }
        }
    }
}

/** Opens T-05 Valo's brain. */
@Composable
private fun BrainEntry(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(SETTINGS_BRAIN_TAG),
        onClick = onOpen,
        haptic = ValoHapticEvent.Tick,
    ) {
        Text(stringResource(R.string.settings_brain_entry), style = ValoTheme.typography.titleSm)
    }
}

/** Opens C-04 Data sources: what Valo reads, whether it may, and statements to import. */
@Composable
private fun DataSourcesEntry(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(SETTINGS_DATA_SOURCES_TAG),
        onClick = onOpen,
        haptic = ValoHapticEvent.Tick,
    ) {
        Text(stringResource(R.string.settings_data_sources_entry), style = ValoTheme.typography.titleMd)
        Spacer(Modifier.height(ValoTheme.spacing.xs))
        Text(
            text = stringResource(R.string.settings_data_sources_body),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
    }
}

/** Opens Region and currency (#243 QA-31): where the user banks, the home currency, the number style. */
@Composable
private fun RegionEntry(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(SETTINGS_REGION_TAG),
        onClick = onOpen,
        haptic = ValoHapticEvent.Tick,
    ) {
        Text(stringResource(R.string.region_title), style = ValoTheme.typography.titleMd)
        Spacer(Modifier.height(ValoTheme.spacing.xs))
        Text(
            text = stringResource(R.string.region_entry_body),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
    }
}

/** Opens Send feedback: the beta's "looks wrong" reports, shared without amounts. */
@Composable
private fun FeedbackEntry(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(SETTINGS_FEEDBACK_TAG),
        onClick = onOpen,
        haptic = ValoHapticEvent.Tick,
    ) {
        Text(stringResource(R.string.feedback_title), style = ValoTheme.typography.titleMd)
        Spacer(Modifier.height(ValoTheme.spacing.xs))
        Text(
            text = stringResource(R.string.feedback_entry_body),
            style = ValoTheme.typography.bodyMd,
            color = ValoTheme.colors.content.secondary,
        )
    }
}

/** Lets UI tests find the screen. */
const val SETTINGS_TEST_TAG = "settings"
internal const val SETTINGS_FEEDBACK_TAG = "settings-feedback"

/** The entry that opens Region and currency. */
const val SETTINGS_REGION_TAG = "settings_region"

/** The entry that opens C-04 Data sources. */
const val SETTINGS_DATA_SOURCES_TAG = "settings_data_sources"

/** The entry that opens T-05 Valo's brain. */
const val SETTINGS_BRAIN_TAG = "settings_brain"

@ValoPreviews
@Composable
private fun SettingsScreenPreview() {
    ValoPreviewTheme {
        SettingsScreen(
            onBack = {},
            onOpenDataSources = {},
            onOpenYourData = {},
            onOpenRegion = {},
            appearanceSection = { AppearanceCard(theme = ThemePreference.System, onThemeSelected = {}) },
            onOpenFeedback = {},
        )
    }
}

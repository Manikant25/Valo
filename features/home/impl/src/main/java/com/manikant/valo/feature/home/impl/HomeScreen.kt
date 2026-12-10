package com.manikant.valo.feature.home.impl

import androidx.activity.compose.ReportDrawn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.R as DesignR

/**
 * Placeholder for H-01 Home. It proves the wiring (splash → NavHost → feature module → design
 * tokens). The money map, Owed card and safe-to-spend arrive in S3.
 */
@Composable
internal fun HomeScreen(
    theme: ThemePreference?,
    onThemeSelected: (ThemePreference) -> Unit,
    modifier: Modifier = Modifier,
    developerEntry: (@Composable () -> Unit)? = null,
) {
    // Time to full display: Home has no async content yet. When the S3 snapshot arrives, switch to
    // ReportDrawnWhen { snapshotLoaded }.
    ReportDrawn()
    Column(
        modifier = modifier
            .semantics { testTagsAsResourceId = true }
            .testTag(HOME_TEST_TAG)
            .fillMaxSize()
            .background(ValoTheme.colors.background.canvas)
            .verticalScroll(rememberScrollState())
            .safeDrawingPadding()
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
    ) {
        Image(
            painter = painterResource(DesignR.drawable.ic_valo_mark),
            contentDescription = null,
            modifier = Modifier
                .size(COMPANION_SIZE)
                .align(Alignment.Start),
        )
        Text(
            text = stringResource(DesignR.string.app_name),
            style = ValoTheme.typography.headlineLg,
            color = ValoTheme.colors.brand.ink,
        )
        ValoCard(Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.home_placeholder_title),
                style = ValoTheme.typography.titleMd,
            )
            Spacer(Modifier.height(ValoTheme.spacing.xs))
            Text(
                text = stringResource(R.string.home_placeholder_body),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
        }
        ThemeCard(theme = theme, onThemeSelected = onThemeSelected, modifier = Modifier.fillMaxWidth())
        developerEntry?.invoke()
    }
}

/** Temporary: Appearance moves to Settings (T-01) when that screen exists. */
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

/** Valo's companion size in the Home header (APP_SPEC §1). */
private val COMPANION_SIZE = 56.dp

@ValoPreviews
@Composable
private fun HomeScreenPreview() {
    ValoPreviewTheme {
        HomeScreen(theme = ThemePreference.System, onThemeSelected = {})
    }
}

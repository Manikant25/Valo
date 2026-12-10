package com.manikant.valo.feature.alerts.impl

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews

/** N-01 Alerts inbox (APP_SPEC §8.6), as a shell: what will be here, and no made-up data. */
@Composable
internal fun AlertsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.alerts_title),
        onBack = onBack,
        modifier = modifier.testTag(ALERTS_TEST_TAG),
    ) { padding ->
        EmptyState(
            title = stringResource(R.string.alerts_empty_title),
            body = stringResource(R.string.alerts_empty_body),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding),
        )
    }
}

/** Lets UI tests find the screen. */
const val ALERTS_TEST_TAG = "alerts"

@ValoPreviews
@Composable
private fun AlertsScreenPreview() {
    ValoPreviewTheme { AlertsScreen(onBack = {}) }
}

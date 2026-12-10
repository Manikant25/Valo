package com.manikant.valo.feature.widgets.impl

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

/** W-01 Home-screen widget (APP_SPEC §8.8), as a shell: what will be here, and no made-up data. */
@Composable
internal fun WidgetsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.widgets_title),
        onBack = onBack,
        modifier = modifier.testTag(WIDGETS_TEST_TAG),
    ) { padding ->
        EmptyState(
            title = stringResource(R.string.widgets_empty_title),
            body = stringResource(R.string.widgets_empty_body),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding),
        )
    }
}

/** Lets UI tests find the screen. */
const val WIDGETS_TEST_TAG = "widgets"

@ValoPreviews
@Composable
private fun WidgetsScreenPreview() {
    ValoPreviewTheme { WidgetsScreen(onBack = {}) }
}

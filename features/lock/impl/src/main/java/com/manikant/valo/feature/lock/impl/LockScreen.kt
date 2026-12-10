package com.manikant.valo.feature.lock.impl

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

/** L-01 App lock (APP_SPEC §3), as a shell: what will be here, and no made-up data. */
@Composable
internal fun LockScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.lock_title),
        onBack = onBack,
        modifier = modifier.testTag(LOCK_TEST_TAG),
    ) { padding ->
        EmptyState(
            title = stringResource(R.string.lock_empty_title),
            body = stringResource(R.string.lock_empty_body),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding),
        )
    }
}

/** Lets UI tests find the screen. */
const val LOCK_TEST_TAG = "lock"

@ValoPreviews
@Composable
private fun LockScreenPreview() {
    ValoPreviewTheme { LockScreen(onBack = {}) }
}

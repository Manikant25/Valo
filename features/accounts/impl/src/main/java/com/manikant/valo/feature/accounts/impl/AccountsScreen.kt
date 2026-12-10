package com.manikant.valo.feature.accounts.impl

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews

/**
 * C-01 Accounts and cards (APP_SPEC §8.5), as a shell: what will be here, and no made-up data. The
 * app shell supplies the title and the navigation around it.
 */
@Composable
internal fun AccountsScreen(modifier: Modifier = Modifier) {
    EmptyState(
        title = stringResource(R.string.accounts_empty_title),
        body = stringResource(R.string.accounts_empty_body),
        modifier = modifier
            .testTag(ACCOUNTS_TEST_TAG)
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    )
}

/** Lets UI tests find the screen. */
const val ACCOUNTS_TEST_TAG = "accounts"

@ValoPreviews
@Composable
private fun AccountsScreenPreview() {
    ValoPreviewTheme { AccountsScreen() }
}

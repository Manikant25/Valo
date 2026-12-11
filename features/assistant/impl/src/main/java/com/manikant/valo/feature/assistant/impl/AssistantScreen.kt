package com.manikant.valo.feature.assistant.impl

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
 * K-01 Chat (APP_SPEC §8.3), as a shell: what will be here, and no made-up data. The app shell
 * supplies the title and the navigation around it.
 */
@Composable
internal fun AssistantScreen(modifier: Modifier = Modifier) {
    EmptyState(
        title = stringResource(R.string.assistant_empty_title),
        body = stringResource(R.string.assistant_empty_body),
        modifier = modifier
            .testTag(ASSISTANT_TEST_TAG)
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    )
}

/** Lets UI tests find the screen. */
const val ASSISTANT_TEST_TAG = "assistant"

@ValoPreviews
@Composable
private fun AssistantScreenPreview() {
    ValoPreviewTheme { AssistantScreen() }
}

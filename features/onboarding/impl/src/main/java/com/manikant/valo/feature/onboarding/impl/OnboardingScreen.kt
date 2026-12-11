package com.manikant.valo.feature.onboarding.impl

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

/** O-01 to O-14 Onboarding (APP_SPEC §4), as a shell: what will be here, and no made-up data. */
@Composable
internal fun OnboardingScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.onboarding_title),
        onBack = onBack,
        modifier = modifier.testTag(ONBOARDING_TEST_TAG),
    ) { padding ->
        EmptyState(
            title = stringResource(R.string.onboarding_empty_title),
            body = stringResource(R.string.onboarding_empty_body),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding),
        )
    }
}

/** Lets UI tests find the screen. */
const val ONBOARDING_TEST_TAG = "onboarding"

@ValoPreviews
@Composable
private fun OnboardingScreenPreview() {
    ValoPreviewTheme { OnboardingScreen(onBack = {}) }
}

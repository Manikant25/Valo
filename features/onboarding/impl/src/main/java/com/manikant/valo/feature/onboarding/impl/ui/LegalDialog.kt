package com.manikant.valo.feature.onboarding.impl.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.manikant.valo.feature.onboarding.impl.R

/** The privacy policy or the terms ([body]), scrolling when it runs long. */
@Composable
internal fun LegalDialog(@StringRes body: Int, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.onboarding_close)) }
        },
        title = {
            val title = if (body == R.string.onboarding_privacy_policy_body) {
                R.string.onboarding_privacy_policy
            } else {
                R.string.onboarding_privacy_terms
            }
            Text(stringResource(title))
        },
        // The draft policy and terms run longer than a short screen (#243 QA-46).
        text = {
            Text(
                text = stringResource(body),
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .testTag(PRIVACY_DIALOG_TEXT_TAG),
            )
        },
    )
}

/** The privacy policy or terms text in its dialog. */
internal const val PRIVACY_DIALOG_TEXT_TAG = "onboarding_privacy_dialog_text"

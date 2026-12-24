package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * K-03 Scam check (APP_SPEC §8.3): a field for the message, a Check button and the verdict. Every
 * verdict text is fixed and human-reviewed (`safety_strings.xml`); the model never sees the
 * message or words the result. The app shell supplies the title and the back arrow.
 */
@Composable
internal fun ScamCheckScreen(
    state: ScamCheckUiState,
    onTextChange: (String) -> Unit,
    onCheck: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .testTag(SCAM_CHECK_TEST_TAG)
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        Text(
            stringResource(R.string.scam_check_intro),
            style = ValoTheme.typography.bodyLg,
            color = ValoTheme.colors.content.secondary,
        )
        OutlinedTextField(
            value = state.text,
            onValueChange = onTextChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(SCAM_CHECK_FIELD_TEST_TAG),
            label = { Text(stringResource(R.string.scam_check_field)) },
            placeholder = { Text(stringResource(R.string.scam_check_hint)) },
            minLines = FIELD_MIN_LINES,
            maxLines = FIELD_MAX_LINES,
        )
        ValoButton(onClick = onCheck, enabled = state.canCheck, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.scam_check_button))
        }
        state.verdict?.let { Verdict(it) }
    }
}

@Composable
private fun Verdict(verdict: ScamVerdict) {
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    when (verdict) {
        is ScamVerdict.Scam -> Banner(
            title = stringResource(R.string.scam_check_scam_title),
            message = scamHelpText(verdict.help),
            tone = StatusTone.Critical,
            modifier = live,
        )

        ScamVerdict.NoKnownPattern -> Banner(
            title = stringResource(R.string.scam_check_clear_title),
            message = stringResource(R.string.scam_check_clear),
            tone = StatusTone.Info,
            modifier = live,
        )
    }
    Text(
        stringResource(R.string.scam_check_how),
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.secondary,
    )
}

/** Lets UI tests find the screen and its field. */
const val SCAM_CHECK_TEST_TAG = "scam_check"
internal const val SCAM_CHECK_FIELD_TEST_TAG = "scam_check_field"

private const val FIELD_MIN_LINES = 5
private const val FIELD_MAX_LINES = 12

package com.manikant.valo.feature.alerts.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.ai.assistant.ScamText
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.alerts.impl.engine.ScamAlert
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** N-02 Scam warning for alert [alertId], with its ViewModel. */
@Composable
internal fun ScamWarningRoute(
    alertId: String,
    onBack: () -> Unit,
    viewModel: ScamWarningViewModel = koinViewModel(key = alertId) { parametersOf(alertId) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScamWarningScreen(
        state = state,
        onBack = onBack,
        onMarkSafe = {
            viewModel.markSafe()
            onBack()
        },
    )
}

/**
 * N-02 Scam warning (APP_SPEC §8.6), full screen: the fixed, human-reviewed warning
 * (`scam_warning_strings.xml`), why the message matched, what to do, and the helpline actions
 * of the active region pack (or the bank and police when no pack names one). *Mark as safe*
 * takes the alert out of the inbox. The message's text is never shown or kept.
 */
@Composable
internal fun ScamWarningScreen(
    state: ScamWarningUiState,
    onBack: () -> Unit,
    onMarkSafe: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.scam_warning_screen_title),
        onBack = onBack,
        modifier = modifier.testTag(SCAM_WARNING_TEST_TAG),
    ) { padding ->
        when (state) {
            ScamWarningUiState.Loading ->
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }

            ScamWarningUiState.Gone -> EmptyState(
                title = stringResource(R.string.scam_warning_gone),
                modifier = Modifier.fillMaxSize().padding(padding),
            )

            is ScamWarningUiState.Shown -> Warning(state.alert, state.help, onMarkSafe, Modifier.padding(padding))
        }
    }
}

@Composable
private fun Warning(alert: ScamAlert, help: ScamText, onMarkSafe: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
    ) {
        Banner(
            title = stringResource(R.string.scam_warning_title),
            message = stringResource(R.string.scam_warning_from, alert.sender),
            tone = StatusTone.Critical,
        )
        Section(stringResource(R.string.scam_warning_why_title)) {
            Text(stringResource(AlertWording.scamReason(alert.rule)), style = ValoTheme.typography.bodyLg)
        }
        Section(stringResource(R.string.scam_warning_do_title)) {
            listOf(R.string.scam_warning_dont_share, R.string.scam_warning_dont_click, R.string.scam_warning_bank_never)
                .forEach { Text("• " + stringResource(it), style = ValoTheme.typography.bodyLg) }
        }
        HelplineActions(help)
        TextButton(onClick = onMarkSafe, modifier = Modifier.fillMaxWidth().testTag(SCAM_WARNING_SAFE_TEST_TAG)) {
            Text(stringResource(R.string.scam_warning_mark_safe))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        Text(title, style = ValoTheme.typography.titleMd, modifier = Modifier.semantics { heading() })
        content()
    }
}

/** The pack's helpline and reporting site as actions; with none, where to turn instead. */
@Composable
private fun HelplineActions(help: ScamText) {
    val uris = LocalUriHandler.current
    val open = { uri: String ->
        // No dialler or browser on the phone: the text on the button still says where to go.
        runCatching { uris.openUri(uri) }
        Unit
    }
    val helpline = help.helpline
    val site = help.reportSite
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
        if (helpline != null) {
            ValoButton(onClick = { open("tel:$helpline") }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.scam_warning_call, helpline))
            }
            Text(
                stringResource(R.string.scam_warning_call_body),
                style = ValoTheme.typography.caption,
                color = ValoTheme.colors.content.secondary,
            )
        } else {
            Text(stringResource(R.string.scam_warning_call_bank), style = ValoTheme.typography.bodyLg)
        }
        if (site != null) {
            ValoOutlinedButton(onClick = { open("https://$site") }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.scam_warning_report, site))
            }
        } else {
            Text(stringResource(R.string.scam_warning_report_generic), style = ValoTheme.typography.bodyLg)
        }
    }
}

/** Lets UI tests find the screen and its "Mark as safe" button. */
const val SCAM_WARNING_TEST_TAG = "scam_warning"
internal const val SCAM_WARNING_SAFE_TEST_TAG = "scam_warning_safe"

@ValoPreviews
@Composable
private fun ScamWarningPreview() {
    ValoPreviewTheme {
        ScamWarningScreen(
            state = ScamWarningUiState.Shown(AlertsPreviewData.scam, ScamText("scam_help_generic")),
            onBack = {},
            onMarkSafe = {},
        )
    }
}

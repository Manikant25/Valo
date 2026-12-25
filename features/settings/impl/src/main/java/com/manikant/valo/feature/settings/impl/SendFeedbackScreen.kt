package com.manikant.valo.feature.settings.impl

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.datastore.feedback.NumberReport
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.feedback.label
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Send feedback (beta): what the tester reported with "Does a number look wrong?", an optional
 * note that warns against typing amounts, and [onShare], which hands the plain-JSON report to the
 * share sheet. Nothing is sent by the app itself.
 */
@Composable
internal fun SendFeedbackScreen(
    state: SendFeedbackUiState,
    onNoteChange: (String) -> Unit,
    onShare: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.feedback_title),
        onBack = onBack,
        modifier = modifier.testTag(SEND_FEEDBACK_TEST_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter)
                .padding(bottom = ValoTheme.spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
        ) {
            Text(
                text = stringResource(R.string.feedback_intro),
                modifier = Modifier.riseIn(0),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
            val reports = state.reports
            SavedReportsSection(reports, Modifier.riseIn(1))
            NoteField(state, onNoteChange, Modifier.riseIn(2))
            ValoButton(
                onClick = onShare,
                enabled = state.canShare,
                modifier = Modifier
                    .fillMaxWidth()
                    .riseIn(SHARE_RISE)
                    .testTag(SEND_FEEDBACK_SHARE_TAG),
            ) {
                Text(stringResource(R.string.feedback_share))
            }
            if (!reports.isNullOrEmpty()) {
                val haptics = LocalValoHaptics.current
                TextButton(
                    onClick = {
                        haptics.perform(ValoHapticEvent.Confirm)
                        onClear()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(SEND_FEEDBACK_CLEAR_TAG),
                ) {
                    Text(stringResource(R.string.feedback_clear))
                }
            }
        }
    }
}

/** The saved reports; deleting them cross-fades the card to its empty line. */
@Composable
private fun SavedReportsSection(reports: List<NumberReport>?, modifier: Modifier = Modifier) {
    Crossfade(
        targetState = reports?.isEmpty(),
        modifier = modifier,
        animationSpec = tween(ValoTheme.motion.mediumMillis),
        label = "saved-reports",
    ) { empty ->
        when (empty) {
            null -> SkeletonCard(Modifier.fillMaxWidth(), lines = 3)
            true -> SavedReports(emptyList())
            false -> SavedReports(reports.orEmpty())
        }
    }
}

@Composable
private fun SavedReports(reports: List<NumberReport>) {
    ValoCard(Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.feedback_saved_title),
            modifier = Modifier.semantics { heading() },
            style = ValoTheme.typography.titleMd,
        )
        if (reports.isEmpty()) {
            Text(
                text = stringResource(R.string.feedback_saved_none),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
            return@ValoCard
        }
        Text(
            text = pluralStringResource(R.plurals.feedback_saved_count, reports.size, reports.size),
            modifier = Modifier.padding(bottom = ValoTheme.spacing.sm),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.secondary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            // Newest first; the export keeps all of them.
            reports.asReversed().take(SHOWN_REPORTS).forEach { report ->
                Column {
                    Text(stringResource(report.problem.label), style = ValoTheme.typography.bodyLg)
                    Text(
                        text = "${report.subject.id} · ${reportDate(report.reportedAtMillis)}",
                        style = ValoTheme.typography.caption,
                        color = ValoTheme.colors.content.secondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteField(state: SendFeedbackUiState, onNoteChange: (String) -> Unit, modifier: Modifier = Modifier) {
    // A note that starts to look like it holds an amount crosses a line: the threshold haptic.
    val haptics = LocalValoHaptics.current
    val warnedBefore = rememberPrevious(state.noteMayHaveAmount, initial = state.noteMayHaveAmount)
    LaunchedEffect(state.noteMayHaveAmount) {
        if (state.noteMayHaveAmount && !warnedBefore) haptics.perform(ValoHapticEvent.Threshold)
    }
    OutlinedTextField(
        value = state.note,
        onValueChange = onNoteChange,
        modifier = modifier
            .fillMaxWidth()
            .testTag(SEND_FEEDBACK_NOTE_TAG),
        label = { Text(stringResource(R.string.feedback_note_label)) },
        supportingText = {
            Text(
                stringResource(
                    if (state.noteMayHaveAmount) R.string.feedback_note_amount_warning else R.string.feedback_note_hint,
                ),
            )
        },
        isError = state.noteMayHaveAmount,
        minLines = 3,
    )
}

private fun reportDate(millis: Long): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    .withZone(ZoneId.systemDefault())
    .format(Instant.ofEpochMilli(millis))

/** The share button rises in after the intro, the reports and the note. */
private const val SHARE_RISE = 3

/** The list stays short on screen; the export has every report. */
private const val SHOWN_REPORTS = 20

/** Lets UI tests find the screen and its controls. */
const val SEND_FEEDBACK_TEST_TAG = "send-feedback"
internal const val SEND_FEEDBACK_SHARE_TAG = "send-feedback-share"
internal const val SEND_FEEDBACK_CLEAR_TAG = "send-feedback-clear"
internal const val SEND_FEEDBACK_NOTE_TAG = "send-feedback-note"

/** Made-up reports for previews and tests; never shown in the app. */
@Suppress("MagicNumber")
internal object SendFeedbackPreviewData {
    private fun report(problem: NumberProblem, total: String, noonUtcMillis: Long) =
        NumberReport(problem, ReportSubject.total(total, "2026-12"), "0.1.0", noonUtcMillis)

    // Noon UTC, so the date reads the same in every time zone a screenshot is taken in.
    val reports = listOf(
        report(NumberProblem.WRONG_AMOUNT, "home.spent", 1_797_249_600_000),
        report(NumberProblem.WRONG_CATEGORY, "home.categories", 1_797_336_000_000),
        report(NumberProblem.DUPLICATE, "home.owed", 1_797_422_400_000),
    )
}

internal class SendFeedbackPreviewStates : PreviewParameterProvider<SendFeedbackUiState> {
    override val values = sequenceOf(
        SendFeedbackUiState(SendFeedbackPreviewData.reports, note = ""),
        SendFeedbackUiState(SendFeedbackPreviewData.reports, note = "It counted 1,200 twice"),
        SendFeedbackUiState(emptyList(), note = ""),
    )
}

@ValoPreviews
@Composable
private fun SendFeedbackScreenPreview(@PreviewParameter(SendFeedbackPreviewStates::class) state: SendFeedbackUiState) {
    ValoPreviewTheme {
        SendFeedbackScreen(state = state, onNoteChange = {}, onShare = {}, onClear = {}, onBack = {})
    }
}

package com.manikant.valo.feature.debug.impl.sources

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.pipeline.CaptureSourceStatus
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.Check
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import com.manikant.valo.feature.debug.impl.ui.label

@Composable
internal fun SourcesScreen(state: SourcesUiState, viewModel: SourcesViewModel, onBack: () -> Unit) {
    DebugScaffold(stringResource(R.string.debug_hub_sources), onBack, state.activity) {
        item { PersonaSection(state, viewModel) }
        state.comparison?.let { comparison -> item { ComparisonSection(comparison, state.outcomes) } }
        item { NotificationSection(state.notifications) }
        item { SmsSection(state, viewModel) }
        item { ClearSection(state, viewModel) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonaSection(state: SourcesUiState, viewModel: SourcesViewModel) {
    Section(stringResource(R.string.debug_sources_personas)) {
        Note(stringResource(R.string.debug_sources_personas_body))
        LabeledCheckbox(
            R.string.debug_sources_with_statements,
            state.choices.withStatements,
            viewModel::setWithStatements,
        )
        LabeledCheckbox(R.string.debug_sources_with_rules, state.choices.withCorrections, viewModel::setWithCorrections)
        if (state.personas.isEmpty()) Note(stringResource(R.string.debug_sources_no_personas))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            state.personas.forEach { persona ->
                Button(onClick = { viewModel.loadPersona(persona) }, enabled = !state.busy) { Text(persona) }
            }
        }
        if (state.liveSkipped > 0) Note(stringResource(R.string.debug_sources_live_skipped, state.liveSkipped))
    }
}

@Composable
private fun LabeledCheckbox(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(stringResource(label), style = ValoTheme.typography.bodyMd)
    }
}

@Composable
private fun ComparisonSection(comparison: PersonaComparison, outcomes: Map<MessageOutcome, Int>) {
    Section(stringResource(R.string.debug_sources_truth, comparison.persona)) {
        CountRow(R.string.debug_sources_count_messages, comparison.messages)
        CountRow(R.string.debug_sources_count_transactions, comparison.transactions)
        Field(stringResource(R.string.debug_sources_unreported), comparison.unreported.toString())
        CountRow(R.string.debug_sources_count_instruments, comparison.instruments)
        CountRow(R.string.debug_sources_count_cycles, comparison.cycles)
        CountRow(R.string.debug_sources_count_statements, comparison.statements)
        Field(
            stringResource(R.string.debug_sources_lines),
            stringResource(R.string.debug_sources_lines_value, comparison.linesMatched, comparison.linesAdded),
        )
        MessageOutcome.entries.filter { it in outcomes }.forEach { outcome ->
            Field(stringResource(outcome.label()), outcomes.getValue(outcome).toString())
        }
        Note(stringResource(R.string.debug_sources_truth_note))
    }
}

@Composable
private fun CountRow(label: Int, check: CountCheck) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Field(
            stringResource(label),
            stringResource(R.string.debug_sources_count_value, check.ours, check.truth),
            Modifier.weight(1f),
        )
        Check(check.matches)
    }
}

@Composable
private fun NotificationSection(status: CaptureSourceStatus?) {
    val context = LocalContext.current
    Section(stringResource(R.string.debug_sources_notifications)) {
        Field(stringResource(R.string.debug_sources_access), accessText(status))
        Note(stringResource(R.string.debug_sources_notifications_body))
        OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
            Text(stringResource(R.string.debug_sources_open_settings))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmsSection(state: SourcesUiState, viewModel: SourcesViewModel) {
    val sms = state.sms
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        viewModel.refreshSources()
    }
    Section(stringResource(R.string.debug_sources_sms)) {
        if (sms == null) {
            Note(stringResource(R.string.debug_sources_sms_absent))
            return@Section
        }
        Field(stringResource(R.string.debug_sources_access), accessText(sms))
        Note(stringResource(R.string.debug_sources_sms_body))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            if (!sms.hasAccess) {
                OutlinedButton(onClick = { permissions.launch(sms.requiredPermissions.toTypedArray()) }) {
                    Text(stringResource(R.string.debug_sources_sms_allow))
                }
            }
            Button(onClick = { viewModel.backfill(BACKFILL_SAMPLE) }, enabled = sms.hasAccess && !state.busy) {
                Text(stringResource(R.string.debug_sources_backfill_latest, BACKFILL_SAMPLE))
            }
            OutlinedButton(onClick = { viewModel.backfill(null) }, enabled = sms.hasAccess && !state.busy) {
                Text(stringResource(R.string.debug_sources_backfill_all))
            }
        }
        state.choices.lastBackfill?.let { Note(stringResource(R.string.debug_sources_backfill_done, it)) }
    }
}

@Composable
private fun accessText(status: CaptureSourceStatus?): String = stringResource(
    if (status?.hasAccess == true) R.string.debug_sources_granted else R.string.debug_sources_not_granted,
)

@Composable
private fun ClearSection(state: SourcesUiState, viewModel: SourcesViewModel) {
    Section(stringResource(R.string.debug_sources_clear)) {
        Note(stringResource(R.string.debug_sources_clear_body))
        OutlinedButton(onClick = viewModel::askToClear, enabled = !state.busy) {
            Text(stringResource(R.string.debug_sources_clear), color = ValoTheme.colors.status.critical)
        }
    }
    if (state.choices.confirmingClear) {
        AlertDialog(
            onDismissRequest = viewModel::cancelClear,
            title = { Text(stringResource(R.string.debug_sources_clear)) },
            text = { Text(stringResource(R.string.debug_sources_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = viewModel::clearAll) { Text(stringResource(R.string.debug_sources_clear_yes)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelClear) { Text(stringResource(R.string.debug_cancel)) }
            },
        )
    }
}

/** "Read the latest 200": enough to see real formats without reading years of inbox. */
private const val BACKFILL_SAMPLE = 200

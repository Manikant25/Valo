package com.manikant.valo.feature.debug.impl.playground

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import com.manikant.valo.feature.debug.impl.ui.Tag
import com.manikant.valo.feature.debug.impl.ui.display

internal fun LazyListScope.extractTab(state: ExtractUiState, viewModel: ExtractViewModel) {
    item { SourceSection(state, viewModel) }
    if (state.source == ExtractSource.Messages) {
        items(state.choices, key = { it.id }) { choice ->
            ChoiceCard(choice, selected = state.selected?.id == choice.id) { viewModel.select(choice) }
        }
    }
    item { RunSection(state, viewModel) }
    if (state.raw.isNotEmpty()) item { RawSection(state.raw) }
    state.comparison?.let { comparison -> item { ComparisonSection(comparison, state.timing) } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceSection(state: ExtractUiState, viewModel: ExtractViewModel) {
    Section(stringResource(R.string.debug_pg_message)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            FilterChip(
                selected = state.source == ExtractSource.Messages,
                onClick = { viewModel.setSource(ExtractSource.Messages) },
                label = { Text(stringResource(R.string.debug_pg_from_messages)) },
            )
            FilterChip(
                selected = state.source == ExtractSource.Paste,
                onClick = { viewModel.setSource(ExtractSource.Paste) },
                label = { Text(stringResource(R.string.debug_pg_paste)) },
            )
        }
        when (state.source) {
            ExtractSource.Messages -> {
                OutlinedTextField(
                    value = state.filter,
                    onValueChange = viewModel::setFilter,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.debug_pg_filter)) },
                    singleLine = true,
                )
                if (state.totalMessages == 0) {
                    Note(stringResource(R.string.debug_pg_messages_none))
                } else {
                    Note(stringResource(R.string.debug_pg_messages_count, state.choices.size, state.totalMessages))
                }
                state.persona?.let { Note(stringResource(R.string.debug_pg_messages_persona, it)) }
            }

            ExtractSource.Paste -> OutlinedTextField(
                value = state.pasted,
                onValueChange = viewModel::setPasted,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.debug_pg_paste_hint)) },
                minLines = PASTE_LINES,
            )
        }
    }
}

@Composable
private fun ChoiceCard(choice: MessageChoice, selected: Boolean, onClick: () -> Unit) {
    ValoCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            if (selected) {
                Tag(
                    stringResource(R.string.debug_pg_selected),
                    container = ValoTheme.colors.status.infoContainer,
                )
            }
            Text(choice.sender, style = ValoTheme.typography.labelLg)
            Text(choice.receivedAt.display(), style = ValoTheme.typography.caption)
        }
        Text(
            choice.body,
            style = ValoTheme.typography.caption,
            maxLines = if (selected) Int.MAX_VALUE else BODY_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RunSection(state: ExtractUiState, viewModel: ExtractViewModel) {
    Section(stringResource(R.string.debug_pg_run)) {
        val ready = when (state.source) {
            ExtractSource.Messages -> state.selected != null
            ExtractSource.Paste -> state.pasted.isNotBlank()
        }
        Button(onClick = viewModel::run, enabled = ready && !state.running) {
            Text(stringResource(if (state.running) R.string.debug_pg_running else R.string.debug_pg_run))
        }
        if (state.notLoaded || state.engine !is EngineState.Loaded) Note(stringResource(R.string.debug_pg_not_loaded))
        state.error?.let { Note(stringResource(R.string.debug_pg_turn_failed, it)) }
        Note(stringResource(R.string.debug_pg_ledger_note))
    }
}

@Composable
private fun RawSection(raw: String) {
    Section(stringResource(R.string.debug_pg_raw)) {
        SelectionContainer {
            Text(raw, style = ValoTheme.typography.caption, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun ComparisonSection(comparison: ExtractionComparison, timing: ExtractTiming?) {
    Section(stringResource(R.string.debug_pg_fields)) {
        if (!comparison.validJson) Note(stringResource(R.string.debug_pg_invalid_json))
        TableRow(
            stringResource(R.string.debug_pg_col_field),
            stringResource(R.string.debug_pg_col_model),
            stringResource(R.string.debug_pg_col_template),
            stringResource(R.string.debug_pg_col_truth),
            header = true,
        )
        comparison.rows.forEach { row ->
            val marks = comparison.hasTruth
            TableRow(
                row.field.key,
                mark(row.model, row.truth, marks),
                mark(row.template, row.truth, marks && comparison.template !is TemplateOutcome.NoMatch),
                row.truth.orDash(),
            )
        }
        comparison.modelCorrect?.let { correct ->
            Field(
                stringResource(R.string.debug_pg_score),
                stringResource(
                    R.string.debug_pg_score_value,
                    correct,
                    comparison.templateCorrect?.toString() ?: stringResource(R.string.debug_pg_template_none),
                ),
            )
        }
        Field(stringResource(R.string.debug_pg_reading), comparison.reading?.let { readingText(it) })
        Field(stringResource(R.string.debug_pg_template), templateText(comparison.template))
        timing?.let { Timing(it) }
    }
}

@Composable
private fun Timing(timing: ExtractTiming) {
    Field(stringResource(R.string.debug_pg_ttft), timing.timeToFirstTokenMs?.let(::seconds))
    Field(stringResource(R.string.debug_pg_total), seconds(timing.totalMs))
    Field(stringResource(R.string.debug_pg_backend_used), timing.backend)
    if (timing.readSystemPrompt) Note(stringResource(R.string.debug_pg_read_prompt))
}

@Composable
private fun TableRow(field: String, model: String, template: String, truth: String, header: Boolean = false) {
    val weight = if (header) FontWeight.SemiBold else FontWeight.Normal
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        listOf(field, model, template, truth).forEach { text ->
            Text(text, style = ValoTheme.typography.caption, fontWeight = weight, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun readingText(reading: PipelineReading): String = when (reading) {
    PipelineReading.Read -> stringResource(R.string.debug_pg_reading_read)
    PipelineReading.NotTransaction -> stringResource(R.string.debug_pg_reading_not_txn)
    is PipelineReading.Unreadable -> stringResource(R.string.debug_pg_reading_unreadable, reading.field)
}

@Composable
private fun templateText(template: TemplateOutcome): String = when (template) {
    is TemplateOutcome.Transaction -> stringResource(R.string.debug_pg_template_txn, template.formatId)
    is TemplateOutcome.Notice -> stringResource(R.string.debug_pg_template_notice, template.formatId)
    TemplateOutcome.NoMatch -> stringResource(R.string.debug_pg_template_none)
}

private const val PASTE_LINES = 3
private const val BODY_LINES = 2

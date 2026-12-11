package com.manikant.valo.feature.debug.impl.playground

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import java.util.Locale

internal fun LazyListScope.chatTab(state: ChatUiState, viewModel: ChatViewModel) {
    item { SystemPromptSection(state, viewModel) }
    item { SeedSection(state, viewModel) }
    items(state.turns, key = { it.id }) { TurnCard(it) }
    item { InputSection(state, viewModel) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SystemPromptSection(state: ChatUiState, viewModel: ChatViewModel) {
    Section(stringResource(R.string.debug_pg_system)) {
        OutlinedTextField(
            value = state.systemPrompt,
            onValueChange = viewModel::setSystemPrompt,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.debug_pg_system_hint)) },
            textStyle = ValoTheme.typography.caption,
            maxLines = SYSTEM_PROMPT_LINES,
            enabled = !state.generating,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            OutlinedButton(
                onClick = viewModel::useToolsPreset,
                enabled = !state.generating && state.toolsPreset.isNotEmpty(),
            ) { Text(stringResource(R.string.debug_pg_tools_preset)) }
            TextButton(onClick = { viewModel.setSystemPrompt("") }, enabled = !state.generating) {
                Text(stringResource(R.string.debug_pg_clear))
            }
        }
        Note(stringResource(R.string.debug_pg_tools_note))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeedSection(state: ChatUiState, viewModel: ChatViewModel) {
    if (state.seeds.isEmpty()) return
    var hinglish by rememberSaveable { mutableStateOf(false) }
    Section(stringResource(R.string.debug_pg_seeds)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            FilterChip(!hinglish, { hinglish = false }, { Text(stringResource(R.string.debug_pg_english)) })
            FilterChip(hinglish, { hinglish = true }, { Text(stringResource(R.string.debug_pg_hinglish)) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            state.seeds.filter { it.hinglish == hinglish }.forEach { seed ->
                SuggestionChip(
                    onClick = { viewModel.ask(seed) },
                    label = { Text(seed.question, style = ValoTheme.typography.caption) },
                    enabled = state.loaded && !state.generating,
                )
            }
        }
    }
}

@Composable
private fun TurnCard(turn: ChatTurn) {
    ValoCard(Modifier.fillMaxWidth()) {
        Text(turn.question, style = ValoTheme.typography.bodyMd, fontWeight = FontWeight.SemiBold)
        if (turn.answer.isNotEmpty()) {
            SelectionContainer { Text(turn.answer, style = ValoTheme.typography.bodyMd) }
        }
        when (turn.status) {
            TurnStatus.Streaming -> Note(stringResource(R.string.debug_pg_turn_streaming))
            TurnStatus.Stopped -> Note(stringResource(R.string.debug_pg_turn_stopped))
            TurnStatus.Failed -> Note(stringResource(R.string.debug_pg_turn_failed, turn.error.orEmpty()))
            TurnStatus.Done -> Unit
        }
        turn.expected?.let { Note(stringResource(R.string.debug_pg_expected, it)) }
        turn.metrics?.let { Metrics(it) }
    }
}

@Composable
private fun Metrics(metrics: TurnMetrics) {
    Field(stringResource(R.string.debug_pg_ttft), metrics.timeToFirstTokenMs?.let(::seconds))
    Field(stringResource(R.string.debug_pg_total), seconds(metrics.totalMs))
    Field(
        stringResource(R.string.debug_pg_speed),
        metrics.tokensPerSecond?.let {
            stringResource(R.string.debug_pg_speed_value, String.format(Locale.ROOT, "%.1f", it))
        },
    )
    Field(stringResource(R.string.debug_pg_decode_tokens), metrics.decodeTokens?.toString())
    Field(
        stringResource(R.string.debug_pg_context),
        metrics.contextTokens?.let { stringResource(R.string.debug_pg_context_value, it) },
    )
    Field(stringResource(R.string.debug_pg_backend_used), metrics.backend)
    if (metrics.readSystemPrompt) Note(stringResource(R.string.debug_pg_read_prompt))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InputSection(state: ChatUiState, viewModel: ChatViewModel) {
    Section(stringResource(R.string.debug_pg_question)) {
        OutlinedTextField(
            value = state.input,
            onValueChange = viewModel::setInput,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.generating,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            if (state.generating) {
                Button(onClick = viewModel::stop) { Text(stringResource(R.string.debug_pg_stop)) }
            } else {
                Button(onClick = viewModel::send, enabled = state.input.isNotBlank()) {
                    Text(stringResource(R.string.debug_pg_send))
                }
            }
            OutlinedButton(onClick = viewModel::newChat, enabled = !state.generating && state.turns.isNotEmpty()) {
                Text(stringResource(R.string.debug_pg_new_chat))
            }
        }
        when (state.notice) {
            ChatNotice.NotLoaded -> Note(stringResource(R.string.debug_pg_not_loaded))
            ChatNotice.Reforked -> Note(stringResource(R.string.debug_pg_reforked))
            null -> if (!state.loaded) Note(stringResource(R.string.debug_pg_not_loaded))
        }
    }
}

private const val SYSTEM_PROMPT_LINES = 8

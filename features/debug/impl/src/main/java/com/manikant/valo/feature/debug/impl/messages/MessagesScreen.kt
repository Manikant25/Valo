package com.manikant.valo.feature.debug.impl.messages

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Tag
import com.manikant.valo.feature.debug.impl.ui.display
import com.manikant.valo.feature.debug.impl.ui.label
import com.manikant.valo.feature.debug.impl.ui.outcomeColor

@Composable
internal fun MessagesScreen(
    state: MessagesUiState,
    viewModel: MessagesViewModel,
    onMessage: (String) -> Unit,
    onBack: () -> Unit,
) {
    val title = stringResource(R.string.debug_messages_title, state.rows.size, state.total)
    DebugScaffold(title, onBack, state.activity) {
        item { Filters(state, viewModel) }
        if (state.rows.isEmpty()) item { Note(stringResource(R.string.debug_messages_empty)) }
        items(state.rows, key = { it.key }) { row -> MessageCard(row, onClick = { onMessage(row.messageId) }) }
    }
}

@Composable
private fun Filters(state: MessagesUiState, viewModel: MessagesViewModel) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        MessageOutcome.entries.filter { it in state.outcomes }.forEach { outcome ->
            FilterChip(
                selected = state.filter.outcome == outcome,
                onClick = { viewModel.toggleOutcome(outcome) },
                label = { Text("${stringResource(outcome.label())} ${state.outcomes.getValue(outcome)}") },
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        state.classes.keys.sorted().forEach { messageClass ->
            FilterChip(
                selected = state.filter.messageClass == messageClass,
                onClick = { viewModel.toggleClass(messageClass) },
                label = { Text("${stringResource(messageClass.label())} ${state.classes.getValue(messageClass)}") },
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        ParsedBy.entries.filter { it in state.parsers }.forEach { parsedBy ->
            FilterChip(
                selected = state.filter.parsedBy == parsedBy,
                onClick = { viewModel.toggleParser(parsedBy) },
                label = { Text("${stringResource(parsedBy.label())} ${state.parsers.getValue(parsedBy)}") },
            )
        }
    }
}

@Composable
private fun MessageCard(row: MessageRow, onClick: () -> Unit) {
    ValoCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Text(row.sender, style = ValoTheme.typography.titleSm, modifier = Modifier.weight(1f))
            Note(row.receivedAt.display())
        }
        Row(
            Modifier.padding(vertical = ValoTheme.spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
        ) {
            Tag(stringResource(row.messageClass.label()))
            Tag(stringResource(row.outcome.label()), container = outcomeColor(row.outcome))
            Tag(stringResource(row.origin.label()))
            row.parsedBy?.let { Tag(stringResource(it.label())) }
        }
        Text(row.text, style = ValoTheme.typography.bodyMd, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

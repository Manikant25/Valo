package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import kotlin.time.Instant

// The chat history with synthetic conversations, empty, and with a search that matches nothing.

private val at = Instant.fromEpochMilliseconds(1_766_000_000_000)

private val previewGroups = listOf(
    HistoryGroup(
        HistoryDay.TODAY,
        listOf(
            HistoryItem(4, "How much did I spend on food this month?", "Food came to ₹9,600 on 31 orders.", 4, at),
            HistoryItem(3, "Did rent go out?", "Yes, ₹8,000 to R. Kumar on 5 Dec.", 2, at),
        ),
    ),
    HistoryGroup(
        HistoryDay.YESTERDAY,
        listOf(HistoryItem(2, "Fuel last month vs this month", "Fuel is ₹640 lower this month.", 6, at)),
    ),
    HistoryGroup(HistoryDay.EARLIER, listOf(HistoryItem(1, "", "What's left to pay on cards?", 2, at))),
)

private val noActions = ChatHistoryActions({}, {}, {}, {}, {}, {})

@Composable
private fun PreviewHistory(state: ChatHistoryUiState) {
    ValoScaffold(
        title = "Chats",
        onBack = {},
        actions = { ChatHistoryMenu(enabled = !state.isEmpty, onDeleteAll = {}) },
    ) { padding ->
        ChatHistoryScreen(state, noActions, Modifier.padding(padding))
    }
}

@ValoPreviews
@Composable
private fun ChatHistoryListPreview() {
    ValoPreviewTheme { PreviewHistory(ChatHistoryUiState(loaded = true, groups = previewGroups)) }
}

@ValoPreviews
@Composable
private fun ChatHistoryEmptyPreview() {
    ValoPreviewTheme { PreviewHistory(ChatHistoryUiState(loaded = true)) }
}

@ValoPreviews
@Composable
private fun ChatHistoryNoMatchPreview() {
    ValoPreviewTheme { PreviewHistory(ChatHistoryUiState(loaded = true, query = "insurance")) }
}

package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.firstTime
import com.manikant.valo.core.designsystem.motion.rememberRiseInOnce
import com.manikant.valo.core.designsystem.motion.riseInIf
import com.manikant.valo.core.designsystem.theme.ValoTheme

/**
 * The chat history (K-01): a search field, then past conversations grouped by day (Today,
 * Yesterday, This week, Earlier), each with its title and a line of preview. Tapping one
 * continues it in the chat; its bin deletes it, with "Undo" in a snackbar. The app's top bar
 * holds [ChatHistoryMenu] ("Delete all chats"). Each part is its own composable so the look can
 * change without touching the logic.
 */
@Composable
internal fun ChatHistoryScreen(state: ChatHistoryUiState, actions: ChatHistoryActions, modifier: Modifier = Modifier) {
    val snackbar = remember { SnackbarHostState() }
    val deleted = stringResource(R.string.chat_history_deleted)
    val undo = stringResource(R.string.chat_history_undo)
    LaunchedEffect(state.undoable) {
        if (state.undoable == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(deleted, actionLabel = undo, duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) actions.onUndo() else actions.onUndoGone()
    }
    Box(modifier.fillMaxSize().testTag(CHAT_HISTORY_TEST_TAG)) {
        Column(Modifier.fillMaxSize()) {
            HistorySearchField(state.query, actions.onQueryChange)
            when {
                !state.loaded -> Unit
                state.isEmpty -> HistoryEmpty(state.query)
                else -> HistoryList(state.groups, onOpen = actions.onOpen, onDelete = actions.onDelete)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun HistorySearchField(query: String, onQueryChange: (String) -> Unit) {
    val haptics = LocalValoHaptics.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.sm)
            .testTag(CHAT_HISTORY_SEARCH_TEST_TAG),
        placeholder = { Text(stringResource(R.string.chat_history_search)) },
        // The placeholder names the field; the glass is decoration.
        leadingIcon = { Icon(painterResource(R.drawable.ic_valo_search), contentDescription = null) },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            {
                IconButton(
                    onClick = {
                        haptics.perform(ValoHapticEvent.Tick)
                        onQueryChange("")
                    },
                ) {
                    Icon(
                        painterResource(com.manikant.valo.core.designsystem.R.drawable.ic_valo_close),
                        stringResource(R.string.chat_history_search_clear),
                    )
                }
            }
        },
        singleLine = true,
    )
}

@Composable
private fun HistoryEmpty(query: String) {
    if (query.isBlank()) {
        EmptyState(
            title = stringResource(R.string.chat_history_empty_title),
            body = stringResource(R.string.chat_history_empty_body),
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        EmptyState(
            title = stringResource(R.string.chat_history_no_match, query.trim()),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun HistoryList(groups: List<HistoryGroup>, onOpen: (Long) -> Unit, onDelete: (Long) -> Unit) {
    val haptics = LocalValoHaptics.current
    // Rows rise in one after another when the list first shows (not again on scrolling back); a
    // deleted row fades and the rows below close the gap.
    val rises = rememberRiseInOnce()
    val still = ValoTheme.motion.reduceMotion
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        var position = 0
        groups.forEach { group ->
            val headerAt = position++
            item(key = "day-${group.day}") {
                HistoryDayHeader(
                    group.day,
                    Modifier
                        .then(if (still) Modifier else Modifier.animateItem(fadeInSpec = null))
                        .riseInIf(rises.firstTime("day-${group.day}"), headerAt),
                )
            }
            group.items.forEach { entry ->
                val rowAt = position++
                item(key = entry.id) {
                    ConversationRow(
                        entry,
                        onOpen = { onOpen(entry.id) },
                        onDelete = {
                            haptics.perform(ValoHapticEvent.Tick)
                            onDelete(entry.id)
                        },
                        modifier = Modifier
                            .then(if (still) Modifier else Modifier.animateItem(fadeInSpec = null))
                            .riseInIf(rises.firstTime(entry.id), rowAt),
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryDayHeader(day: HistoryDay, modifier: Modifier = Modifier) {
    Text(
        stringResource(
            when (day) {
                HistoryDay.TODAY -> R.string.chat_history_today
                HistoryDay.YESTERDAY -> R.string.chat_history_yesterday
                HistoryDay.THIS_WEEK -> R.string.chat_history_this_week
                HistoryDay.EARLIER -> R.string.chat_history_earlier
            },
        ),
        modifier = modifier
            .padding(top = ValoTheme.spacing.md)
            .semantics { heading() },
        style = ValoTheme.typography.labelLg,
        color = ValoTheme.colors.content.secondary,
    )
}

/** One conversation: its title, a line of preview and how long it is, and a bin to delete it. */
@Composable
private fun ConversationRow(
    item: HistoryItem,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = item.title.ifBlank { stringResource(R.string.chat_history_untitled) }
    ValoCard(modifier.fillMaxWidth(), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xxs)) {
                Text(title, style = ValoTheme.typography.titleSm, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.preview.isNotBlank()) {
                    Text(
                        item.preview,
                        style = ValoTheme.typography.bodyMd,
                        color = ValoTheme.colors.content.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    pluralStringResource(R.plurals.chat_history_messages, item.messageCount, item.messageCount),
                    style = ValoTheme.typography.caption,
                    color = ValoTheme.colors.content.tertiary,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(painterResource(R.drawable.ic_valo_delete), stringResource(R.string.chat_history_delete, title))
            }
        }
    }
}

/** The history's top-bar menu: "Delete all chats", after asking. Hidden while there is nothing to delete. */
@Composable
internal fun ChatHistoryMenu(enabled: Boolean, onDeleteAll: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    if (!enabled) return
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_valo_more), stringResource(R.string.chat_history_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_history_delete_all)) },
                onClick = {
                    open = false
                    confirming = true
                },
            )
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.chat_history_delete_all_title)) },
            text = { Text(stringResource(R.string.chat_history_delete_all_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        onDeleteAll()
                    },
                ) { Text(stringResource(R.string.chat_history_delete_all_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(R.string.chat_history_cancel)) }
            },
        )
    }
}

/** Lets UI tests find the screen and its search field. */
const val CHAT_HISTORY_TEST_TAG = "chat_history"
internal const val CHAT_HISTORY_SEARCH_TEST_TAG = "chat_history_search"

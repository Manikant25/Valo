package com.manikant.valo.feature.assistant.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.UserNote

/**
 * K-04 "What Valo knows" (APP_SPEC §6): what Valo keeps about the user and puts in its prompts,
 * so "how does the AI know that?" is answered before it's asked. For now that is the notes: each
 * can be edited or deleted, new ones added, and "Forget everything about me" deletes them all
 * (transactions stay). The profile block joins when the profile exists.
 */
@Composable
internal fun WhatValoKnowsScreen(
    state: WhatValoKnowsUiState,
    actions: WhatValoKnowsActions,
    modifier: Modifier = Modifier,
) {
    var editing by remember { mutableStateOf<NoteEdit?>(null) }
    var forgetting by remember { mutableStateOf(false) }
    NotesList(
        notes = state.notes,
        onEdit = { editing = it },
        onDelete = actions.onDelete,
        onForget = { forgetting = true },
        modifier = modifier,
    )
    editing?.let { edit ->
        NoteDialog(
            edit,
            onSave = { text ->
                editing = null
                if (edit.id == null) actions.onAdd(text) else actions.onUpdate(edit.id, text)
            },
            onDismiss = { editing = null },
        )
    }
    if (forgetting) {
        ForgetDialog(
            onConfirm = {
                forgetting = false
                actions.onForgetAll()
            },
            onDismiss = { forgetting = false },
        )
    }
}

/** The intro, the notes (or an empty state), and the buttons to add a note and forget them all. */
@Composable
private fun NotesList(
    notes: List<UserNote>?,
    onEdit: (NoteEdit) -> Unit,
    onDelete: (String) -> Unit,
    onForget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag(WHAT_VALO_KNOWS_TEST_TAG),
        contentPadding = PaddingValues(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        item(key = "intro") {
            Text(
                stringResource(R.string.notes_intro),
                style = ValoTheme.typography.bodyLg,
                color = ValoTheme.colors.content.secondary,
            )
        }
        item(key = "heading") {
            Text(
                stringResource(R.string.notes_heading),
                modifier = Modifier.semantics { heading() },
                style = ValoTheme.typography.titleSm,
            )
        }
        when {
            notes == null -> Unit

            notes.isEmpty() -> item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.notes_empty_title),
                    body = stringResource(R.string.notes_empty_body),
                )
            }

            else -> items(notes, key = { it.id }) { note ->
                NoteCard(note, onEdit = { onEdit(NoteEdit(note.id, note.text)) }, onDelete = { onDelete(note.id) })
            }
        }
        item(key = "add") {
            ValoButton(onClick = { onEdit(NoteEdit(null, "")) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.notes_add))
            }
        }
        if (!notes.isNullOrEmpty()) {
            item(key = "forget") {
                ValoOutlinedButton(onClick = onForget, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.notes_forget))
                }
            }
        }
    }
}

/** A note being written: [id] null for a new one. */
private data class NoteEdit(val id: String?, val text: String)

@Composable
private fun NoteCard(note: UserNote, onEdit: () -> Unit, onDelete: () -> Unit) {
    ValoCard(Modifier.fillMaxWidth()) {
        Text(note.text, style = ValoTheme.typography.bodyLg)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onEdit) { Text(stringResource(R.string.notes_edit)) }
            TextButton(onClick = onDelete) { Text(stringResource(R.string.notes_delete)) }
        }
    }
}

@Composable
private fun NoteDialog(edit: NoteEdit, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember(edit) { mutableStateOf(edit.text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (edit.id == null) R.string.notes_add else R.string.notes_edit_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().testTag(NOTE_FIELD_TEST_TAG),
                placeholder = { Text(stringResource(R.string.notes_hint)) },
                maxLines = NOTE_MAX_LINES,
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text.trim()) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.notes_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.notes_cancel)) } },
    )
}

@Composable
private fun ForgetDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.notes_forget_title)) },
        text = { Text(stringResource(R.string.notes_forget_body)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.notes_forget_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.notes_cancel)) } },
    )
}

/** Lets UI tests find the screen and the note field. */
const val WHAT_VALO_KNOWS_TEST_TAG = "what_valo_knows"
internal const val NOTE_FIELD_TEST_TAG = "note_field"

private const val NOTE_MAX_LINES = 4

package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.assistant.NoteRepository
import com.manikant.valo.core.model.UserNote
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What K-04 can do with the notes. */
internal class WhatValoKnowsActions(
    val onAdd: (String) -> Unit,
    val onUpdate: (id: String, text: String) -> Unit,
    val onDelete: (id: String) -> Unit,
    val onForgetAll: () -> Unit,
)

/** K-04's state: the notes, oldest first, or null until they are read. */
internal data class WhatValoKnowsUiState(val notes: List<UserNote>? = null)

/** K-04 "What Valo knows": shows the notes and changes them in the [NoteRepository]. */
internal class WhatValoKnowsViewModel(private val repository: NoteRepository) : ViewModel() {

    val state: StateFlow<WhatValoKnowsUiState> = repository.notes
        .map { WhatValoKnowsUiState(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), WhatValoKnowsUiState())

    /** Saves [text] as a note; blank text saves nothing. */
    fun add(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch { repository.add(text) }
    }

    /** Changes note [id] to [text]; blank text deletes nothing and changes nothing. */
    fun update(id: String, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch { repository.update(id, text) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.delete(id) }
    }

    fun forgetAll() {
        viewModelScope.launch { repository.forgetAll() }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

package com.manikant.valo.feature.settings.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.datastore.feedback.FeedbackExporter
import com.manikant.valo.core.datastore.feedback.NumberReport
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What Send feedback shows: `null` reports until the saved file is read. */
internal data class SendFeedbackUiState(val reports: List<NumberReport>?, val note: String) {
    val noteMayHaveAmount: Boolean get() = FeedbackExporter.noteMayHaveAmount(note)
    val canShare: Boolean get() = !reports.isNullOrEmpty() || note.isNotBlank()
}

/**
 * Send feedback: the saved reports, the tester's optional note, and the text handed to the share
 * sheet ([exportText]). Nothing is sent from here; the tester picks the app.
 */
internal class SendFeedbackViewModel(private val store: NumberReportStore, private val exporter: FeedbackExporter) :
    ViewModel() {

    private val note = MutableStateFlow("")

    val state: StateFlow<SendFeedbackUiState> = combine(store.reports, note.asStateFlow()) { reports, text ->
        SendFeedbackUiState(reports, text)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = SendFeedbackUiState(reports = null, note = ""),
    )

    fun onNoteChange(text: String) {
        note.value = text.take(FeedbackExporter.MAX_NOTE_LENGTH)
    }

    fun exportText(): String = exporter.export(state.value.reports.orEmpty(), note.value)

    fun onClear() {
        viewModelScope.launch {
            store.clear()
            note.value = ""
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

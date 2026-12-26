package com.manikant.valo.feature.assistant.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.assistant.AnswerMarkdown
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.model.ChatConversationSummary
import com.manikant.valo.core.model.DeletedChatConversation
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** Which day group a conversation is listed under, by when it was last used. */
internal enum class HistoryDay { TODAY, YESTERDAY, THIS_WEEK, EARLIER }

/** One conversation in the history list. */
internal data class HistoryItem(
    val id: Long,
    /** Blank for a conversation whose first question isn't known; the screen names it. */
    val title: String,
    /** A line of its latest words, or of the words that matched the search. */
    val preview: String,
    val messageCount: Int,
    val updatedAt: Instant,
)

internal data class HistoryGroup(val day: HistoryDay, val items: List<HistoryItem>)

/** The chat history screen's state. */
internal data class ChatHistoryUiState(
    /** False until the conversations have been read. */
    val loaded: Boolean = false,
    val query: String = "",
    /** The conversations (or the search's matches), newest first, grouped by day. */
    val groups: List<HistoryGroup> = emptyList(),
    /** The conversation just deleted, while "Undo" is offered. */
    val undoable: DeletedChatConversation? = null,
) {
    val isEmpty: Boolean get() = groups.isEmpty()
}

/** What the chat history screen can do. */
internal class ChatHistoryActions(
    val onQueryChange: (String) -> Unit,
    val onOpen: (Long) -> Unit,
    val onDelete: (Long) -> Unit,
    val onUndo: () -> Unit,
    val onUndoGone: () -> Unit,
    val onDeleteAll: () -> Unit,
)

/**
 * The chat history (K-01): past conversations grouped by day, a search over their titles and
 * words, opening one to continue it in the chat ([switch]), deleting one with "Undo", and
 * "Delete all chats". Days are counted in [zone] from [clock].
 */
internal class ChatHistoryViewModel(
    private val history: ChatHistory,
    private val switch: ChatSwitch,
    private val clock: Clock = Clock.System,
    private val zone: TimeZone = TimeZone.currentSystemDefault(),
) : ViewModel() {

    private val mutableState = MutableStateFlow(ChatHistoryUiState())
    val state: StateFlow<ChatHistoryUiState> = mutableState.asStateFlow()

    private var listing: Job? = null

    init {
        refresh()
    }

    fun onQueryChange(query: String) {
        mutableState.update { it.copy(query = query) }
        refresh()
    }

    /** Continues conversation [id] in the chat; the screen then goes back to it. */
    fun open(id: Long) = switch.open(id)

    fun delete(id: Long) {
        viewModelScope.launch {
            val deleted = runCatching { history.delete(id) }.getOrNull() ?: return@launch
            switch.deleted(id)
            mutableState.update { it.copy(undoable = deleted) }
            list()
        }
    }

    /** Puts the conversation just deleted back. */
    fun undo() {
        val deleted = state.value.undoable ?: return
        mutableState.update { it.copy(undoable = null) }
        viewModelScope.launch {
            runCatching { history.restore(deleted) }
            list()
        }
    }

    /** The "Undo" offer has gone without being taken. */
    fun undoGone() = mutableState.update { it.copy(undoable = null) }

    fun deleteAll() {
        mutableState.update { it.copy(undoable = null) }
        viewModelScope.launch {
            runCatching { history.deleteAll() }
            switch.deletedAll()
            list()
        }
    }

    private fun refresh() {
        listing?.cancel()
        listing = viewModelScope.launch { list() }
    }

    private suspend fun list() {
        val query = state.value.query
        val found = runCatching { history.search(query) }.getOrDefault(emptyList())
        // A newer query may have been typed while this one ran.
        if (query != state.value.query) return
        mutableState.update { it.copy(loaded = true, groups = group(found)) }
    }

    private fun group(conversations: List<ChatConversationSummary>): List<HistoryGroup> {
        val today = clock.now().toLocalDateTime(zone).date
        return conversations
            .groupBy { dayOf(it.conversation.updatedAt.toLocalDateTime(zone).date, today) }
            .map { (day, items) -> HistoryGroup(day, items.map { it.toItem() }) }
            .sortedBy { it.day }
    }

    private fun dayOf(date: LocalDate, today: LocalDate): HistoryDay = when {
        date >= today -> HistoryDay.TODAY
        date == today.minus(DatePeriod(days = 1)) -> HistoryDay.YESTERDAY
        date > today.minus(DatePeriod(days = WEEK_DAYS)) -> HistoryDay.THIS_WEEK
        else -> HistoryDay.EARLIER
    }

    private fun ChatConversationSummary.toItem() =
        HistoryItem(conversation.id, conversation.title, previewLine(preview), messageCount, conversation.updatedAt)

    private companion object {
        /** "This week": the last seven days, today included. */
        const val WEEK_DAYS = 7
    }
}

/** An answer's words on one line, without its Markdown (#274). */
private fun previewLine(text: String): String = AnswerMarkdown.plainText(text).replace(WHITESPACE, " ").trim()

private val WHITESPACE = Regex("""\s+""")

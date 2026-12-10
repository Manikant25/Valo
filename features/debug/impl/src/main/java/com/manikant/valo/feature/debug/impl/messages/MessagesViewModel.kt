package com.manikant.valo.feature.debug.impl.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlin.time.Instant

/** `null` means "all". */
internal data class MessageFilter(val outcome: MessageOutcome? = null, val messageClass: MessageClass? = null)

internal data class MessageRow(
    /** Unique in the list: a duplicate repeats its message's id. */
    val key: String,
    val messageId: String,
    val sender: String,
    val receivedAt: Instant,
    val messageClass: MessageClass?,
    val outcome: MessageOutcome,
    val origin: MessageOrigin,
    val text: String,
)

internal data class MessagesUiState(
    val filter: MessageFilter = MessageFilter(),
    /** Newest first, filtered. */
    val rows: List<MessageRow> = emptyList(),
    val total: Int = 0,
    val outcomes: Map<MessageOutcome, Int> = emptyMap(),
    val classes: Map<MessageClass, Int> = emptyMap(),
    val activity: Activity? = null,
)

/** Every message the pipeline saw, with its class and what became of it, filtered by either. */
internal class MessagesViewModel(repository: PipelineRepository) : ViewModel() {

    private val filter = MutableStateFlow(MessageFilter())

    val uiState: StateFlow<MessagesUiState> = combine(repository.state, filter, ::toUiState)
        .stateIn(viewModelScope, WHILE_SUBSCRIBED, toUiState(repository.state.value, filter.value))

    /** Picks [outcome], or clears it when it is already picked. */
    fun toggleOutcome(outcome: MessageOutcome?) =
        filter.update { it.copy(outcome = outcome.takeUnless { o -> o == it.outcome }) }

    fun toggleClass(messageClass: MessageClass?) =
        filter.update { it.copy(messageClass = messageClass.takeUnless { c -> c == it.messageClass }) }
}

private fun toUiState(state: PipelineState, filter: MessageFilter): MessagesUiState {
    val traces = state.messages
    val rows = traces.withIndex()
        .filter { (_, trace) -> filter.outcome == null || trace.outcome == filter.outcome }
        .filter { (_, trace) -> filter.messageClass == null || trace.messageClass == filter.messageClass }
        .map { (index, trace) -> trace.toRow(index) }
    return MessagesUiState(
        filter = filter,
        rows = rows,
        total = traces.size,
        outcomes = traces.groupingBy { it.outcome }.eachCount(),
        classes = traces.mapNotNull { it.messageClass }.groupingBy { it }.eachCount(),
        activity = state.activity,
    )
}

private fun MessageTrace.toRow(index: Int) = MessageRow(
    key = "${message.id}#$index",
    messageId = message.id,
    sender = message.sender,
    receivedAt = message.receivedAt,
    messageClass = messageClass,
    outcome = outcome,
    origin = origin,
    text = message.body,
)

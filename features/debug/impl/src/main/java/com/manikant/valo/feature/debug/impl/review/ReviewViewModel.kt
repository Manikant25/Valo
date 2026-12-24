package com.manikant.valo.feature.debug.impl.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.domain.ingest.review.ReviewItem
import com.manikant.valo.feature.debug.impl.ui.WHILE_SUBSCRIBED
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class ReviewUiState(
    /** Oldest message first. */
    val items: List<ReviewItem> = emptyList(),
    /** The item whose fields the user is editing. */
    val editing: ReviewForm? = null,
    val activity: Activity? = null,
)

/**
 * The review queue: confirm a reading as proposed, correct its fields first, or dismiss it.
 * Confirming teaches a learned template for the sender's format; for a message from an
 * unexpected sender, only when the user trusts the sender ([confirmAndTrustSender]).
 */
internal class ReviewViewModel(private val repository: PipelineRepository) : ViewModel() {

    private val editing = MutableStateFlow<ReviewForm?>(null)

    val uiState: StateFlow<ReviewUiState> = combine(repository.state, editing) { state, form ->
        ReviewUiState(
            state.reviewQueue,
            form?.takeIf { f ->
                state.reviewQueue.any { it.id == f.itemId }
            },
            state.activity,
        )
    }.stateIn(viewModelScope, WHILE_SUBSCRIBED, ReviewUiState(repository.state.value.reviewQueue))

    /** Confirms [item] as the parser read it. */
    fun confirm(item: ReviewItem) {
        if (item.proposal == null) {
            edit(item)
        } else {
            viewModelScope.launch { repository.confirm(item.id) }
        }
    }

    /** Confirms [item], from an unexpected sender, as read, and trusts the sender for its format. */
    fun confirmAndTrustSender(item: ReviewItem) {
        if (item.proposal == null) return
        viewModelScope.launch { repository.confirm(item.id, rememberSender = true) }
    }

    fun edit(item: ReviewItem) {
        editing.value = ReviewForm.of(item)
    }

    fun update(change: (ReviewForm) -> ReviewForm) = editing.update { form ->
        form?.let(change)?.copy(shownError = null)
    }

    fun cancelEdit() {
        editing.value = null
    }

    /** Confirms the edited fields, or shows the first one that can't be read. */
    fun saveEdit() {
        val form = editing.value ?: return
        val extraction = form.toExtraction()
        if (extraction == null) {
            editing.value = form.copy(shownError = form.error())
            return
        }
        editing.value = null
        viewModelScope.launch { repository.confirm(form.itemId, extraction) }
    }

    fun dismiss(item: ReviewItem) {
        viewModelScope.launch { repository.dismiss(item.id) }
    }
}

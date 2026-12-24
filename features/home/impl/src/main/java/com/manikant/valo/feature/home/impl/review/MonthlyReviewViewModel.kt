package com.manikant.valo.feature.home.impl.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.ai.assistant.review.ReviewSource
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.review.MonthlyReviewRepository
import com.manikant.valo.core.data.review.MonthlyReviewState
import com.manikant.valo.domain.review.ReviewFact
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What H-04 shows. */
internal sealed interface MonthlyReviewUiState {
    data object Loading : MonthlyReviewUiState

    /** Nothing was recorded in [month]. */
    data class Empty(val month: String) : MonthlyReviewUiState

    data class Ready(
        val month: String,
        val paragraph: String,
        /** Who wrote [paragraph]; while [writing], the template stands in. */
        val byValo: Boolean,
        val writing: Boolean,
        val facts: List<ReviewFact>,
    ) : MonthlyReviewUiState
}

/**
 * H-04's state: the repository's review in the user's numbering style, which the screen passes in
 * ([setNumbering]). Collected only while the screen is on: leaving it for a few seconds cancels
 * the model's rewrite (the repository keeps a finished one).
 */
internal class MonthlyReviewViewModel(repository: MonthlyReviewRepository) : ViewModel() {

    private val numbering = MutableStateFlow<NumberingStyle?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<MonthlyReviewUiState> = numbering.filterNotNull()
        .distinctUntilChanged()
        .flatMapLatest { repository.review(it) }
        .map { it.toUiState() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), MonthlyReviewUiState.Loading)

    fun setNumbering(style: NumberingStyle) {
        numbering.value = style
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

internal fun MonthlyReviewState.toUiState(): MonthlyReviewUiState = when (this) {
    MonthlyReviewState.Loading -> MonthlyReviewUiState.Loading

    is MonthlyReviewState.Ready -> if (review.isEmpty) {
        MonthlyReviewUiState.Empty(review.monthName)
    } else {
        MonthlyReviewUiState.Ready(
            month = review.monthName,
            paragraph = paragraph.text,
            byValo = paragraph.source == ReviewSource.MODEL,
            writing = writing,
            facts = review.facts,
        )
    }
}

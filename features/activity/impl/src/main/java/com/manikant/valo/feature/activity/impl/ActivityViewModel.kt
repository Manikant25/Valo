package com.manikant.valo.feature.activity.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/**
 * A-01's list, read from the same ledger Home and chat read, so a rebuild (a correction, a new
 * message, a tag) shows here as soon as it is published. The rows are built once per rebuild; search
 * and filters run over them off the main thread, the search a moment after the last keystroke.
 */
@OptIn(FlowPreview::class)
internal class ActivityViewModel(
    private val pipeline: PipelineRepository,
    private val today: (TimeZone) -> LocalDate = { Clock.System.todayIn(it) },
    worker: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val filter = MutableStateFlow(ActivityFilter())

    /** What the search field shows: at once, while the list follows [SEARCH_DEBOUNCE_MILLIS] later. */
    val query: StateFlow<String> get() = queryText.asStateFlow()
    private val queryText = MutableStateFlow("")

    private val ledgerRows = pipeline.state
        .map { it.ledger to it.restored }
        .distinctUntilChanged()
        .map { (ledger, restored) ->
            val rows = ledger.activityRows()
            LedgerRows(rows, facetsOf(rows), ledger.homeCurrency, ledger.zone, restored)
        }
        .flowOn(worker)

    private val searched = queryText.debounce { if (it.isEmpty()) 0L else SEARCH_DEBOUNCE_MILLIS }

    val state: StateFlow<ActivityUiState> = combine(ledgerRows, filter, searched) { ledger, filter, query ->
        val applied = filter.copy(query = query)
        val kept = ledger.rows.filtered(applied, today(ledger.zone))
        ActivityUiState(
            days = kept.byDay(),
            restored = ledger.restored,
            total = ledger.rows.size,
            filter = applied,
            facets = ledger.facets,
            summary = summaryOf(kept, ledger.home).takeIf { !applied.isDefault },
        )
    }
        .flowOn(worker)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), ActivityUiState())

    fun search(text: String) {
        queryText.value = text.take(MAX_QUERY)
    }

    fun setFilter(change: (ActivityFilter) -> ActivityFilter) {
        filter.update { change(it).copy(query = "") }
    }

    /**
     * Tags the payee of [transactionId] with the category the user picked, or named ([name]: a new
     * one like "Gym", or a v1 category's name). Every payment to it, past and future, follows.
     */
    fun tag(transactionId: String, categoryId: String? = null, name: String? = null) {
        val id = categoryId ?: name?.let(Categories::idFor) ?: return
        viewModelScope.launch { pipeline.tagMerchant(transactionId, id) }
    }

    /** Takes away the tag of [transactionId]'s payee: its payments get what Valo finds for them, or none. */
    fun untag(transactionId: String) {
        viewModelScope.launch { pipeline.tagMerchant(transactionId, null) }
    }

    /** Clears the search and every filter. */
    fun clear() {
        queryText.value = ""
        filter.value = ActivityFilter()
    }

    private class LedgerRows(
        val rows: List<ActivityRow>,
        val facets: ActivityFacets,
        val home: Currency,
        val zone: TimeZone,
        val restored: Boolean,
    )

    private companion object {
        /** Survives a configuration change without restarting the upstream flow. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val SEARCH_DEBOUNCE_MILLIS = 150L
        const val MAX_QUERY = 100
    }
}

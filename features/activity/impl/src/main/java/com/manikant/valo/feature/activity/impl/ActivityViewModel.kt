package com.manikant.valo.feature.activity.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.feedback.NumberProblem
import com.manikant.valo.core.common.feedback.ReportSubject
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.receipt.ReceiptPhotos
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TransactionEdit
import com.manikant.valo.core.model.fx.FxRate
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
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/**
 * A-01's list, read from the same ledger Home and chat read, so a rebuild (a correction, a new
 * message, a tag) shows here as soon as it is published. The rows are built once per rebuild; search
 * and filters run over them off the main thread, the search a moment after the last keystroke.
 */
@OptIn(FlowPreview::class)
@Suppress("TooManyFunctions") // One per thing the list can do: search, filter, tag, edit, report.
internal class ActivityViewModel(
    private val pipeline: PipelineRepository,
    private val reports: NumberReportStore,
    private val receiptPhotos: ReceiptPhotos,
    private val today: (TimeZone) -> LocalDate = { Clock.System.todayIn(it) },
    worker: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val filter = MutableStateFlow(ActivityFilter())

    /** What the search field shows: at once, while the list follows [SEARCH_DEBOUNCE_MILLIS] later. */
    val query: StateFlow<String> get() = queryText.asStateFlow()
    private val queryText = MutableStateFlow("")

    private val ledgerRows = pipeline.state
        .map { Triple(it.ledger, it.excludedTransactions, it.restored) }
        .distinctUntilChanged()
        .map { (ledger, excluded, restored) ->
            val rows = ledger.activityRows()
            LedgerRows(
                rows,
                ledger.rowsOf(excluded, excluded = true),
                facetsOf(rows),
                ledger.homeCurrency,
                ledger.zone,
                restored,
            )
        }
        .flowOn(worker)

    private val searched = queryText.debounce { if (it.isEmpty()) 0L else SEARCH_DEBOUNCE_MILLIS }

    /** Ids of the receipt photos Valo kept, so a payment from a scanned receipt can show its photo. */
    private val photoIds = receiptPhotos.photos.map { photos -> photos.mapTo(HashSet()) { it.id } as Set<String> }

    /** The kept photo of a receipt's bytes, for a thumbnail or `null` when it is gone. */
    suspend fun receiptImage(id: String): ByteArray? = receiptPhotos.image(id)

    val state: StateFlow<ActivityUiState> = combine(ledgerRows, filter, searched, photoIds) {
            ledger,
            filter,
            query,
            photos,
        ->
        val applied = filter.copy(query = query)
        // Excluded transactions are listed only when the type filter asks for them, to restore one.
        val pool = if (ActivityFlow.EXCLUDED in applied.flows) ledger.withExcluded() else ledger.rows
        val kept = pool.filtered(applied, today(ledger.zone))
        ActivityUiState(
            days = kept.byDay(),
            restored = ledger.restored,
            total = ledger.rows.size,
            filter = applied,
            facets = ledger.facets,
            summary = summaryOf(kept, ledger.home).takeIf { !applied.isDefault },
            receiptPhotoIds = photos,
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

    /**
     * Saves the user's changes to [row]: a [payee] name, a [note] and a [kind] for any transaction;
     * an [amount] and a [date] only for one added by hand (the repository keeps a captured one's
     * as the bank said). Merged with what was edited before.
     */
    fun edit(row: ActivityRow, change: RowChange) {
        val current = editOf(row.id)
        val zone = pipeline.state.value.ledger.zone
        val edit = current.copy(
            payee = change.payee.trim().takeIf { it.isNotEmpty() && it != row.title } ?: current.payee,
            note = change.note.trim().takeIf { it != row.note.orEmpty() } ?: current.note,
            kind = change.kind.takeIf { it != row.kind } ?: current.kind,
            amount = if (row.manual) change.amount?.takeIf { it != row.amount } ?: current.amount else null,
            occurredAt = if (row.manual) {
                change.date?.takeIf { it != row.date }?.let { LocalDateTime(it, row.time).toInstant(zone) }
                    ?: current.occurredAt
            } else {
                null
            },
        )
        viewModelScope.launch { pipeline.editTransaction(edit) }
    }

    /** Leaves [row] out: a captured one is excluded (restorable), one added by hand is deleted. */
    fun remove(row: ActivityRow) {
        val hidden = if (row.manual) TransactionEdit.Hidden.DELETED else TransactionEdit.Hidden.EXCLUDED
        viewModelScope.launch { pipeline.editTransaction(editOf(row.id).copy(hidden = hidden)) }
    }

    /** Brings an excluded [row] back into the ledger. */
    fun restore(row: ActivityRow) {
        viewModelScope.launch { pipeline.editTransaction(editOf(row.id).copy(hidden = TransactionEdit.Hidden.NONE)) }
    }

    /**
     * The text of the bank message [row] was read from, while Valo still has it (messages read in
     * this session; a restored ledger kept none), so the user can see what it said.
     */
    fun bankMessage(row: ActivityRow): String? {
        val state = pipeline.state.value
        val refs = state.ledger.sourcesOf(row.id).mapTo(HashSet()) { it.rawRef }
        return state.messages.firstOrNull { it.message.id in refs }?.message?.body
    }

    /**
     * "This number looks wrong" for a captured [row]: saves the local report (the kind of problem
     * and the transaction's id, never an amount) and applies the user's fix: their amount or date as
     * a correction, their name for the payee, or a duplicate or not-mine payment excluded.
     */
    fun looksWrong(row: ActivityRow, wrong: WrongNumber) {
        val current = editOf(row.id)
        val zone = pipeline.state.value.ledger.zone
        val fixed = when (wrong.problem) {
            NumberProblem.WRONG_AMOUNT -> wrong.amount?.let { current.copy(amount = it, correction = true) }

            NumberProblem.WRONG_DATE -> wrong.date?.let {
                current.copy(occurredAt = LocalDateTime(it, row.time).toInstant(zone), correction = true)
            }

            NumberProblem.WRONG_MERCHANT -> wrong.payee?.trim()?.takeIf {
                it.isNotEmpty()
            }?.let { current.copy(payee = it) }

            NumberProblem.DUPLICATE, NumberProblem.NOT_MINE -> current.copy(hidden = TransactionEdit.Hidden.EXCLUDED)

            else -> null
        }
        viewModelScope.launch {
            // A statement line's id may not be a reportable id; the fix still applies.
            runCatching { ReportSubject.transaction(row.id) }.getOrNull()?.let { reports.record(wrong.problem, it) }
            fixed?.let { pipeline.editTransaction(it) }
        }
    }

    /** The bank's amount and date again for [row], keeping its other edits. */
    fun undoCorrection(row: ActivityRow) {
        val current = editOf(row.id)
        viewModelScope.launch {
            pipeline.editTransaction(current.copy(amount = null, occurredAt = null, correction = false))
        }
    }

    /** A-02's content for transaction [id] as the pipeline shows it now; `null` when it is gone. */
    fun detail(id: String): TransactionDetail? =
        pipeline.state.value.detailOf(id)?.copy(receiptPhotoId = receiptPhotoOf(id))

    /** The kept photo of the receipt [id] was saved from: its source's raw reference, when a photo exists. */
    private fun receiptPhotoOf(id: String): String? {
        val kept = state.value.receiptPhotoIds
        return pipeline.state.value.ledger.sourcesOf(id).firstOrNull { it.rawRef in kept }?.rawRef
    }

    /**
     * Sets the rate for [row]'s currency on its day, as 1 of it = [text] of the home currency
     * ("90.5"); `null` forgets the user's rate. Every amount in that currency that day without a
     * card-billed rate converts with it.
     */
    fun setRate(row: ActivityRow, text: String?) {
        val home = pipeline.state.value.ledger.homeCurrency
        val from = row.amount.currency
        if (from == home) return
        val rate = text?.let { runCatching { FxRate.parse(from, home, row.date, it) }.getOrNull() ?: return }
        viewModelScope.launch { pipeline.setRate(from, home, row.date, rate) }
    }

    private fun editOf(id: String): TransactionEdit =
        pipeline.state.value.transactionEdits.firstOrNull { it.transactionId == id } ?: TransactionEdit(id)

    /** Clears the search and every filter. */
    fun clear() {
        queryText.value = ""
        filter.value = ActivityFilter()
    }

    data class LedgerInput(
        val ledger: LedgerView,
        val excluded: List<Transaction>,
        val restored: Boolean,
        val corrected: Set<String>,
    )

    private fun PipelineState.correctedIds(): Set<String> =
        transactionEdits.filter { it.correction }.mapTo(HashSet()) { it.transactionId }

    private class LedgerRows(
        val rows: List<ActivityRow>,
        val excluded: List<ActivityRow>,
        val facets: ActivityFacets,
        val home: Currency,
        val zone: TimeZone,
        val restored: Boolean,
    ) {
        fun withExcluded(): List<ActivityRow> =
            (rows + excluded).sortedWith(compareByDescending<ActivityRow> { it.date }.thenByDescending { it.time })
    }

    private companion object {
        /** Survives a configuration change without restarting the upstream flow. */
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val SEARCH_DEBOUNCE_MILLIS = 150L
        const val MAX_QUERY = 100
    }
}

package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.feature.alerts.api.UnreadAlerts
import com.manikant.valo.feature.alerts.impl.engine.Alert
import com.manikant.valo.feature.alerts.impl.engine.AlertsEngine
import com.manikant.valo.feature.alerts.impl.engine.isIn
import com.manikant.valo.feature.alerts.impl.store.AlertsStore
import com.manikant.valo.feature.alerts.impl.store.ScamRecord
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/** One alert in the inbox and whether the user has opened it. */
data class InboxAlert(val alert: Alert, val read: Boolean)

/**
 * N-01's alerts: worked out from the pipeline's ledger and live messages ([AlertsEngine]) each time
 * either changes, plus the scam records kept in [store], less what the user dismissed; newest
 * first. Also the bell's badge ([count]).
 */
class AlertsInbox(
    private val pipeline: PipelineRepository,
    private val store: AlertsStore,
    private val clock: Clock,
    private val workDispatcher: CoroutineDispatcher,
) : UnreadAlerts {
    private val engine = AlertsEngine()

    /** Every alert, dismissed ones too (a scam warning can still be opened); `null` while the ledger is restored. */
    val everything: Flow<List<Alert>?> = combine(
        pipeline.state,
        store.state.map {
            it.scams
        }.distinctUntilChanged(),
        ::all,
    )
        .distinctUntilChanged()
        .flowOn(workDispatcher)

    /** The inbox: alerts not dismissed, newest first; `null` while the ledger is restored. */
    val alerts: Flow<List<InboxAlert>?> = combine(everything, store.state) { all, stored ->
        all?.filter { !it.isIn(stored.dismissed) }?.map { InboxAlert(it, it.isIn(stored.read)) }
    }.distinctUntilChanged()

    override val count: Flow<Int> = alerts.map { list -> list?.count { !it.read } ?: 0 }.distinctUntilChanged()

    suspend fun markRead(id: String) {
        store.update { if (id in it.read) it else it.copy(read = it.read + id) }
    }

    suspend fun markAllRead(ids: List<String>) {
        store.update { state -> state.copy(read = state.read + ids.filter { it !in state.read }) }
    }

    /** Takes the alert out of the inbox for good; "Mark as safe" on a scam warning does this too. */
    suspend fun dismiss(id: String) {
        store.update { if (id in it.dismissed) it else it.copy(dismissed = it.dismissed + id, read = it.read + id) }
    }

    private fun all(state: PipelineState, storedScams: List<ScamRecord>): List<Alert>? {
        if (state.activity?.kind == ActivityKind.RESTORING) return null
        val ledger = state.ledger
        val today = clock.now().toLocalDateTime(ledger.snapshot.zone).date
        val scams = storedScams + AlertsEngine.liveScams(state.messages)
        return engine.alerts(ledger, today, scams)
            .sortedWith(compareByDescending<Alert> { it.at }.thenBy { it.id })
    }
}

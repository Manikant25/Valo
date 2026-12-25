package com.manikant.valo.core.data.home

import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.fixtureGapAnchors
import com.manikant.valo.domain.engines.PaydayDetector
import com.manikant.valo.domain.engines.SafeToSpendEngine
import com.manikant.valo.domain.engines.perCurrency
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import com.manikant.valo.domain.engines.SafeToSpend as EngineSafeToSpend

/**
 * Safe to spend today from the SafeToSpend engine (#29): money held minus card bills and bills due
 * before the next payday, spread over the days left. Recomputed only when the ledger changes.
 *
 * When the engine can't work it out (no payday detected, no bank balance known), Home keeps saying
 * so instead of showing a guess; when amounts with no exchange rate would make the number wrong,
 * Home shows what has no rate instead ([SafeToSpend.Incomplete]).
 */
internal class EngineSafeToSpendSource(
    pipeline: PipelineRepository,
    private val clock: Clock,
    workDispatcher: CoroutineDispatcher,
) : SafeToSpendSource {

    override val safeToSpend: Flow<SafeToSpend> = pipeline.state
        .map(::Inputs)
        .distinctUntilChanged()
        .map { it.toSafeToSpend() }
        .distinctUntilChanged()
        .flowOn(workDispatcher)

    private fun Inputs.toSafeToSpend(): SafeToSpend {
        if (restoring) return SafeToSpend.NotAvailableYet
        val snapshot = state.ledger.snapshot
        val today = clock.todayIn(snapshot.zone)
        val result = SafeToSpendEngine(snapshot).today(
            today = today,
            payday = PaydayDetector(snapshot).detect(),
            anchors = state.fixtureGapAnchors(),
        )
        return when (result) {
            is EngineSafeToSpend.Available -> if (result.incomplete) {
                SafeToSpend.Incomplete(
                    balances = perCurrency(result.notConvertedBalances + result.notConvertedMoves),
                    dues = result.notConvertedDues,
                )
            } else {
                SafeToSpend.Available(
                    today = result.perDay,
                    payday = result.payday,
                    notCounted = result.notConvertedBalances,
                )
            }

            is EngineSafeToSpend.Unavailable -> SafeToSpend.NotAvailableYet
        }
    }

    /** What the number reads, so a progress update alone doesn't recompute it. */
    private class Inputs(val state: PipelineState) {
        val restoring = state.activity?.kind == ActivityKind.RESTORING
        private val key = listOf(restoring, state.ledger, state.fixture)

        override fun equals(other: Any?): Boolean = other is Inputs && other.key == key

        override fun hashCode(): Int = key.hashCode()
    }
}

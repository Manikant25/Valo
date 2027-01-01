package com.manikant.valo.core.data.home

import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** Home's money map, worked out once per ledger change and shared by every screen that shows it. */
interface HomeRepository {

    /** [HomeState.Loading] until the stored ledger has been read. */
    val home: StateFlow<HomeState>

    /**
     * How many messages the on-device model is still reading, while it reads them; 0 otherwise.
     * The figures on show can still change meanwhile (#243 QA-33).
     */
    val stillReading: Flow<Int> get() = flowOf(0)

    /** Suspends until [home] is no longer loading (the splash waits on this, under its cap). */
    suspend fun awaitLoaded() {
        home.first { it !is HomeState.Loading }
    }

    /** The user's answer to Home's "Is [payee] you?" ([HomeSnapshot.ownNameQuestion], #294). */
    suspend fun answerOwnName(payee: String, isOwn: Boolean) = Unit
}

/**
 * Recomputes the snapshot on [workDispatcher] only when what it reads changes (the ledger, the
 * statements' balances, the persona's truth), never for progress updates, and keeps the latest in
 * a [StateFlow] that starts as soon as the repository is created.
 */
internal class DefaultHomeRepository(
    private val pipeline: PipelineRepository,
    private val clock: Clock,
    scope: CoroutineScope,
    workDispatcher: CoroutineDispatcher,
) : HomeRepository {

    override val home: StateFlow<HomeState> = pipeline.state
        .map(::Inputs)
        .distinctUntilChanged()
        .map { it.toHomeState() }
        .flowOn(workDispatcher)
        .stateIn(scope, SharingStarted.Eagerly, HomeState.Loading)

    override val stillReading: Flow<Int> = pipeline.state
        .map { state -> state.modelQueue.let { if (it.running) it.waiting else 0 } }
        .distinctUntilChanged()

    override suspend fun answerOwnName(payee: String, isOwn: Boolean) = pipeline.decideOwnName(payee, isOwn)

    private fun Inputs.toHomeState(): HomeState = if (restoring) {
        HomeState.Loading
    } else {
        state.homeSnapshot(clock.todayIn(state.ledger.snapshot.zone))?.let(HomeState::Ready) ?: HomeState.Empty
    }

    /** What the snapshot reads, so a progress update alone doesn't recompute it. */
    private class Inputs(val state: PipelineState) {
        val restoring = state.activity?.kind == ActivityKind.RESTORING
        private val key = listOf(restoring, state.ledger, state.statements, state.owedAnchors, state.fixture)

        override fun equals(other: Any?): Boolean = other is Inputs && other.key == key

        override fun hashCode(): Int = key.hashCode()
    }
}

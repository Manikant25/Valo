package com.manikant.valo.core.data.llm

import com.manikant.valo.core.model.SourceType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Background model work. Message text lives in memory only (PROJECT §6), so work resumed in a new
 * process re-reads [sourceType] (the SMS inbox, at most [limit] messages) before it carries on;
 * answers stored before the restart are reused, not asked again.
 */
data class ModelWorkRequest(val sourceType: SourceType? = null, val limit: Int? = null)

/** Where the background model work is, for the developer screens. */
enum class ModelWorkState {
    Idle,

    /** Scheduled, waiting for its constraints (battery not low; charging, for the rest of a long queue). */
    Waiting,

    Running,
}

/** How a run of the model over the waiting messages ended. */
enum class ModelRunOutcome {
    /** Nothing is waiting any more. */
    Done,

    /** It stopped at its message limit; more are waiting. */
    MoreLeft,

    /** The model can't be used (lite mode); the rest stays in review. */
    Lite,
}

/** Schedules [com.manikant.valo.core.data.pipeline.PipelineRepository.runModelWork] in the background. */
interface ModelWorkScheduler {
    val state: Flow<ModelWorkState>

    /** Runs the model over the waiting messages soon; [replace] stops work already scheduled first. */
    fun schedule(request: ModelWorkRequest, replace: Boolean = true)

    /** The queue isn't done: carry on once the phone is charging. */
    fun continueWhenCharging(request: ModelWorkRequest)

    fun cancel()
}

/** No background work (builds without a model): what no template reads stays in review. */
object NoModelWorkScheduler : ModelWorkScheduler {
    override val state: Flow<ModelWorkState> = flowOf(ModelWorkState.Idle)

    override fun schedule(request: ModelWorkRequest, replace: Boolean) = Unit

    override fun continueWhenCharging(request: ModelWorkRequest) = Unit

    override fun cancel() = Unit
}

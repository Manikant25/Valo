package com.manikant.valo.core.data.review

import com.manikant.valo.ai.assistant.review.MonthlyReviewWriter
import com.manikant.valo.ai.assistant.review.ReviewFallback
import com.manikant.valo.ai.assistant.review.ReviewParagraph
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.assistant.GoalSource
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.fixtureGapAnchors
import com.manikant.valo.core.database.PlanStore
import com.manikant.valo.domain.review.MonthlyReview
import com.manikant.valo.domain.review.MonthlyReviewComposer
import com.manikant.valo.domain.tools.AssistantLedger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/** The monthly review screen's content (APP_SPEC H-04). */
sealed interface MonthlyReviewState {
    /** The ledger is still being read. */
    data object Loading : MonthlyReviewState

    /**
     * The facts and the paragraph. While [writing], the paragraph is the template and the model is
     * rewriting it; the next state carries the rewrite, or the template again with its fallback.
     */
    data class Ready(val review: MonthlyReview, val paragraph: ReviewParagraph, val writing: Boolean = false) :
        MonthlyReviewState
}

/** The monthly review of the month before today: the composer's facts, then the model's paragraph. */
interface MonthlyReviewRepository {
    /**
     * [MonthlyReviewState.Loading], then the facts with the template at once, then (when the model
     * may be used) its paragraph. Amounts are written in [numbering]. Cancelling the collector
     * stops the model.
     */
    fun review(numbering: NumberingStyle): Flow<MonthlyReviewState>

    /** The facts only, never the model (for the notification); waits for the stored ledger. */
    suspend fun facts(numbering: NumberingStyle): MonthlyReview
}

/**
 * [MonthlyReviewRepository] over the pipeline's ledger and Plan's goals, built as the assistant's
 * tools see them ([AssistantLedger]). The composer runs on [workDispatcher]; the writer on its
 * own. A paragraph that came out of the model (or failed a check on it) is kept for the same
 * facts, so opening the review again doesn't run the model again; a timeout or a model that
 * couldn't run is tried again next time.
 */
internal class DefaultMonthlyReviewRepository(
    private val pipeline: StateFlow<PipelineState>,
    private val plan: PlanStore,
    private val writer: MonthlyReviewWriter,
    private val clock: Clock,
    private val workDispatcher: CoroutineDispatcher,
) : MonthlyReviewRepository {

    private val lock = Mutex()
    private var kept: Pair<MonthlyReview, ReviewParagraph>? = null

    override fun review(numbering: NumberingStyle): Flow<MonthlyReviewState> = flow {
        emit(MonthlyReviewState.Loading)
        val review = facts(numbering)
        val known = lock.withLock { kept?.takeIf { it.first == review }?.second }
        when {
            review.isEmpty -> emit(
                MonthlyReviewState.Ready(review, ReviewParagraph.template(review, ReviewFallback.EMPTY)),
            )

            known != null -> emit(MonthlyReviewState.Ready(review, known))

            else -> {
                emit(MonthlyReviewState.Ready(review, ReviewParagraph.template(review), writing = true))
                val paragraph = writer.write(review)
                if (paragraph.fallback !in RETRIED) lock.withLock { kept = review to paragraph }
                emit(MonthlyReviewState.Ready(review, paragraph))
            }
        }
    }

    override suspend fun facts(numbering: NumberingStyle): MonthlyReview {
        val state = pipeline.first { it.activity?.kind != ActivityKind.RESTORING }
        val inputs = plan.inputs.first()
        val goals = GoalSource.of(plan).goals()
        return withContext(workDispatcher) {
            val snapshot = state.ledger.snapshot
            val ledger = AssistantLedger.toolLedger(
                snapshot = snapshot,
                today = clock.todayIn(snapshot.zone),
                style = numbering,
                payeeNames = state.ledger.payeeNames(),
                balanceAnchors = state.fixtureGapAnchors(),
                owedAnchors = state.owedAnchors,
                goals = goals,
                merchantAliases = state.ledger.merchantAliases,
            )
            MonthlyReviewComposer(ledger, inputs.contributions).compose()
        }
    }

    private companion object {
        /** Fallbacks that may not happen next time, so their template isn't kept. */
        val RETRIED = setOf(ReviewFallback.TIMEOUT, ReviewFallback.MODEL_ERROR, ReviewFallback.NO_MODEL)
    }
}

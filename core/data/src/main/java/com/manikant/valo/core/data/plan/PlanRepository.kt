package com.manikant.valo.core.data.plan

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.data.pipeline.fixtureGapAnchors
import com.manikant.valo.core.database.PlanInputs
import com.manikant.valo.core.database.PlanStore
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CoolingOffItem
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalContribution
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.MoneyMonth
import com.manikant.valo.core.model.WishStatus
import com.manikant.valo.domain.engines.BudgetEngine
import com.manikant.valo.domain.engines.BudgetPeriods
import com.manikant.valo.domain.engines.CutSimulator
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.DuesEngine
import com.manikant.valo.domain.engines.FreeTrialDetector
import com.manikant.valo.domain.engines.GoalEngine
import com.manikant.valo.domain.engines.GoalProgress
import com.manikant.valo.domain.engines.PaydayDetector
import com.manikant.valo.domain.engines.RecurringEngine
import com.manikant.valo.domain.engines.SafeToSpendEngine
import com.manikant.valo.domain.engines.SetAsides
import com.manikant.valo.domain.engines.SpendEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import java.util.UUID
import kotlin.time.Clock

/** Plan's data (APP_SPEC §8.4): the user's goals, budgets and wishes, worked out against the ledger. */
interface PlanRepository {

    /** [PlanState.Loading] until the stored ledger has been read. */
    val plan: StateFlow<PlanState>

    /** Saves a new or changed goal. */
    suspend fun saveGoal(goal: Goal)

    suspend fun deleteGoal(id: String)

    /** Puts [amount] into envelope goal [goalId] today (or takes it out, when negative). */
    suspend fun addContribution(goalId: String, amount: Money)

    suspend fun saveBudget(budget: Budget)

    suspend fun deleteBudget(categoryId: String)

    /** Adds an item to the cooling-off list (or records it as bought, for "Buy anyway"). */
    suspend fun addWish(name: String, price: Money, goalId: String?, status: WishStatus = WishStatus.WAITING)

    /**
     * Marks wish [id] bought or dropped; [WishStatus.WAITING] ("keep waiting") starts its 48 hours
     * again.
     */
    suspend fun decideWish(id: String, status: WishStatus)

    suspend fun deleteWish(id: String)

    /** Today in the user's time zone. */
    fun today(): LocalDate
}

/**
 * Recomputes Plan on [workDispatcher] whenever the ledger or the user's plan changes (never for
 * progress updates), while someone is watching.
 */
internal class DefaultPlanRepository(
    private val pipeline: PipelineRepository,
    private val store: PlanStore,
    private val clock: Clock,
    scope: CoroutineScope,
    workDispatcher: CoroutineDispatcher,
    /** The user's money month (calendar or payday to payday) decides how budgets run. */
    moneyMonth: Flow<MoneyMonth> = flowOf(MoneyMonth.CALENDAR),
    /** The O-11 safety buffer, kept back from safe-to-spend with the goals' savings (#243 QA-16). */
    safetyBuffer: Flow<Money?> = flowOf(null),
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : PlanRepository {

    override val plan: StateFlow<PlanState> = combine(
        pipeline.state.map(::Inputs).distinctUntilChanged(),
        store.inputs,
        moneyMonth.distinctUntilChanged(),
        safetyBuffer.distinctUntilChanged(),
    ) { ledger, inputs, month, buffer -> ledger.toPlanState(inputs, month, buffer) }
        .flowOn(workDispatcher)
        .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), PlanState.Loading)

    override fun today(): LocalDate = clock.todayIn(pipeline.state.value.ledger.snapshot.zone)

    override suspend fun saveGoal(goal: Goal) = store.saveGoal(goal)

    override suspend fun deleteGoal(id: String) = store.deleteGoal(id)

    override suspend fun addContribution(goalId: String, amount: Money) =
        store.saveContribution(GoalContribution(newId(), goalId, today(), amount))

    override suspend fun saveBudget(budget: Budget) = store.saveBudget(budget)

    override suspend fun deleteBudget(categoryId: String) = store.deleteBudget(categoryId)

    override suspend fun addWish(name: String, price: Money, goalId: String?, status: WishStatus) {
        val now = clock.now()
        val decided = if (status == WishStatus.WAITING) null else now
        store.saveCoolingOff(CoolingOffItem(newId(), name.trim(), price, now, status, goalId, decided))
    }

    override suspend fun decideWish(id: String, status: WishStatus) {
        val item = store.inputs.first().coolingOff.firstOrNull { it.id == id } ?: return
        val now = clock.now()
        val changed = if (status == WishStatus.WAITING) {
            item.copy(status = status, addedAt = now, decidedAt = null)
        } else {
            item.copy(status = status, decidedAt = now)
        }
        store.saveCoolingOff(changed)
    }

    override suspend fun deleteWish(id: String) = store.deleteCoolingOff(id)

    private fun Inputs.toPlanState(inputs: PlanInputs, moneyMonth: MoneyMonth, buffer: Money?): PlanState {
        if (restoring) return PlanState.Loading
        val ledger = state.ledger
        val snapshot = ledger.snapshot
        val today = clock.todayIn(snapshot.zone)
        val anchors = state.fixtureGapAnchors()
        val goalEngine = GoalEngine(snapshot)
        val budgetEngine = BudgetEngine(snapshot)
        val budgeted = inputs.budgets.map { it.categoryId }.toSet()
        val payday = PaydayDetector(snapshot).detect()
        // Pay cycles need a payday; without one budgets stay on calendar months, as safe-to-spend does.
        val periods = payday?.takeIf { moneyMonth == MoneyMonth.PAYDAY_TO_PAYDAY }
            ?.let(BudgetPeriods::payCycles) ?: BudgetPeriods.CALENDAR
        val dues = DuesEngine(snapshot).upcoming(DateRange(today, today.plus(DUES_AHEAD_DAYS, DateTimeUnit.DAY)), today)
        val names = ledger.payeeNames() + ledger.instruments.associate { it.id to it.label }
        val recent = SpendEngine(snapshot).spent(CutSimulator.lastNinetyDays(today)).byCategory
            .filterValues { it.minor > 0L }
            .toList()
            .sortedWith(compareByDescending<Pair<String, Money>> { it.second }.thenBy { it.first })
        return PlanState.Ready(
            PlanSnapshot(
                today = today,
                homeCurrency = snapshot.homeCurrency,
                goals = inputs.goals.map { goalEngine.progress(it, inputs.contributions, today, anchors) }
                    .sortedWith(
                        compareByDescending<GoalProgress> { it.goal.priority }
                            .thenBy { it.goal.targetDate },
                    ),
                budgets = inputs.budgets.mapNotNull { budgetEngine.pace(it, today, periods) },
                suggestions = budgetEngine.suggestions(today).filter { it.categoryId !in budgeted },
                nextDues = dues.open.filter { it.date >= today || it.overdue }.take(PlanSnapshot.NEXT_DUES),
                recurring = RecurringEngine(snapshot).recurring(today).active,
                safeToSpend = SafeToSpendEngine(snapshot)
                    .today(today, payday, anchors, SetAsides(inputs.goals, inputs.contributions, buffer)),
                coolingOff = inputs.coolingOff.sortedByDescending { it.addedAt },
                savingsAccounts = ledger.instruments.filter { it.type == InstrumentType.BANK_ACCOUNT },
                cards = ledger.instruments.filter { it.type == InstrumentType.CREDIT_CARD },
                recentCategories = recent,
                names = names,
                ledger = snapshot,
                trials = FreeTrialDetector(snapshot).trials(today),
            ),
        )
    }

    /** What Plan reads from the pipeline, so a progress update alone doesn't recompute it. */
    private class Inputs(val state: PipelineState) {
        val restoring = state.activity?.kind == ActivityKind.RESTORING
        private val key = listOf(restoring, state.ledger, state.fixture)

        override fun equals(other: Any?): Boolean = other is Inputs && other.key == key

        override fun hashCode(): Int = key.hashCode()
    }

    private companion object {
        /** The overview's next dues look this far ahead. */
        const val DUES_AHEAD_DAYS = 60
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

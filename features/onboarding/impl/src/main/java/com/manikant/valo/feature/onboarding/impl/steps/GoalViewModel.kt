package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.Feasibility
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.GoalTracking
import com.manikant.valo.domain.engines.Cadence
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import java.util.UUID

/** O-12's goal templates. */
internal enum class GoalTemplate {
    EmergencyFund,
    Trip,
    Gadget,
    Festival,
    Wedding,
    Education,
    Custom,
}

internal data class GoalDraft(
    val template: GoalTemplate? = null,
    val name: String = "",
    val amountText: String = "",
    val months: Int = DEFAULT_MONTHS,
) {
    companion object {
        const val DEFAULT_MONTHS = 12
        val MONTH_CHOICES = listOf(3, 6, 12, 24)
    }
}

internal data class GoalUiState(
    val draft: GoalDraft = GoalDraft(),
    val currency: Currency? = null,
    val target: Money? = null,
    /** The instant check: the monthly saving needed against the usual surplus; `null` until it can be worked out. */
    val feasibility: Feasibility? = null,
    /** Three months of the recurring costs Valo found: the emergency fund's suggestion. */
    val emergencySuggestion: Money? = null,
    val saved: Boolean = false,
) {
    val canSave: Boolean get() = target != null && draft.name.isNotBlank() && !saved
}

/**
 * O-12 First goal (optional): a template, an amount and a date, checked at once against the
 * usual surplus (Plan's feasibility check), and saved as a Plan goal (a virtual envelope).
 */
internal class GoalViewModel(
    private val plan: PlanRepository,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val draft = MutableStateFlow(GoalDraft())
    private val saved = MutableStateFlow(false)

    val state: StateFlow<GoalUiState> = combine(plan.plan, draft, saved) { planState, draft, saved ->
        val snapshot = (planState as? PlanState.Ready)?.snapshot
        val currency = snapshot?.homeCurrency
        val target = currency?.let { parseAmount(draft.amountText, it) }
        GoalUiState(
            draft = draft,
            currency = currency,
            target = target,
            feasibility = if (snapshot != null && target != null) {
                snapshot.feasibility(target, snapshot.today.plus(draft.months, DateTimeUnit.MONTH))
            } else {
                null
            },
            emergencySuggestion = snapshot?.let { s ->
                s.recurring.filter {
                    it.active && it.cadence is Cadence.Months &&
                        it.expectedAmount.currency == s.homeCurrency
                }
                    .fold(Money.zero(s.homeCurrency)) { sum, series -> sum + series.expectedAmount }
                    .takeIf { it.minor > 0L }
                    ?.let { it * EMERGENCY_MONTHS }
            },
            saved = saved,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), GoalUiState())

    /** Picks a template; [name] is its label, and the emergency fund fills in its suggested amount. */
    fun chooseTemplate(template: GoalTemplate, name: String) {
        val suggestion = state.value.emergencySuggestion
        draft.update {
            it.copy(
                template = template,
                name = if (template == GoalTemplate.Custom) "" else name,
                amountText = if (template == GoalTemplate.EmergencyFund &&
                    suggestion != null
                ) {
                    amountInput(suggestion)
                } else {
                    it.amountText
                },
            )
        }
    }

    fun setName(name: String) = draft.update { it.copy(name = name) }

    fun setAmount(text: String) = draft.update { it.copy(amountText = text) }

    fun setMonths(months: Int) = draft.update { it.copy(months = months) }

    /** Saves the goal to Plan; the caller moves on once it returns. */
    fun save(then: () -> Unit) {
        val current = state.value
        val target = current.target ?: return
        if (!current.canSave) return
        saved.value = true
        viewModelScope.launch {
            val today = plan.today()
            plan.saveGoal(
                Goal(
                    id = newId(),
                    name = current.draft.name.trim(),
                    target = target,
                    targetDate = today.plus(current.draft.months, DateTimeUnit.MONTH),
                    tracking = GoalTracking.VIRTUAL_ENVELOPE,
                    createdOn = today,
                ),
            )
            then()
        }
    }

    private companion object {
        const val EMERGENCY_MONTHS = 3
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

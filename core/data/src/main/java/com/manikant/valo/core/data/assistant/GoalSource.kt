package com.manikant.valo.core.data.assistant

import com.manikant.valo.core.database.PlanStore
import com.manikant.valo.core.model.Goal
import kotlinx.coroutines.flow.first

/** The user's goals as the chat's tools see them: the ones set up in Plan. */
fun interface GoalSource {
    /** The current goals, read fresh for each question. */
    suspend fun goals(): List<Goal>

    companion object {
        val NONE = GoalSource { emptyList() }

        /**
         * [store]'s goals in the order Plan shows them (higher priority first, then the nearer
         * date), so the money snapshot's few goals are the ones the user ranks highest.
         */
        fun of(store: PlanStore): GoalSource = GoalSource {
            store.inputs.first().goals.sortedWith(PLAN_ORDER)
        }

        private val PLAN_ORDER = compareByDescending<Goal> { it.priority }
            .thenBy { it.targetDate }
            .thenBy { it.id }
    }
}

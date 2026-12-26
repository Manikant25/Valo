package com.manikant.valo.core.data.home

import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.database.PlanStore
import com.manikant.valo.domain.engines.SetAsides
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf

/**
 * What safe-to-spend keeps back besides dues, for Home and the chat (#243 QA-16): the goals and
 * envelope contributions from Plan, and the safety buffer from "About you" (O-11).
 */
fun interface SetAsideSource {
    fun setAsides(): Flow<SetAsides>

    companion object {
        val NONE = SetAsideSource { flowOf(SetAsides.NONE) }

        fun of(plan: PlanStore, profile: UserProfileRepository) = SetAsideSource {
            combine(plan.inputs, profile.profile) { inputs, user ->
                SetAsides(inputs.goals, inputs.contributions, user.safetyBuffer)
            }.distinctUntilChanged()
        }
    }
}

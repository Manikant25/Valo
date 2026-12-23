package com.manikant.valo.feature.plan.impl

import com.manikant.valo.core.data.plan.PlanRepository
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class PlanModuleTest {

    /** `:core:data` provides the repository when `:app` assembles the graph. */
    @Test
    fun planModuleNeedsOnlyThePlanRepository() {
        planModule.verify(extraTypes = listOf(PlanRepository::class))
    }
}

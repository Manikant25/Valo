package com.manikant.valo.feature.alerts.impl

import com.manikant.valo.feature.alerts.api.UnreadAlerts
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.dsl.koinApplication
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class AlertsModuleTest {

    @Test
    fun alertsModuleNeedsNothingFromOutside() {
        alertsModule.verify()
    }

    /** Until alerts are recorded, the bell has no badge. */
    @Test
    fun nothingIsUnreadYet() = runTest {
        val unread = koinApplication { modules(alertsModule) }.koin.get<UnreadAlerts>()
        assertEquals(0, unread.count.first())
    }
}

package com.manikant.valo.feature.alerts.impl.store

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class StoreNoticeSwitchesTest {

    @Test
    fun bothStartOnAndFollowTheSettings() = runTest {
        val store = InMemoryAlertsStore()
        val switches = StoreNoticeSwitches(store)
        assertEquals(true, switches.backgroundReading.first())
        assertEquals(true, switches.answersReady.first())

        store.update { it.copy(settings = it.settings.copy(backgroundReading = false)) }
        assertEquals(false, switches.backgroundReading.first())
        assertEquals(true, switches.answersReady.first())

        store.update { it.copy(settings = it.settings.copy(answersReady = false)) }
        assertEquals(false, switches.answersReady.first())
    }
}

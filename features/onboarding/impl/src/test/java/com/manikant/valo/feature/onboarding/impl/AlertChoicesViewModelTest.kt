package com.manikant.valo.feature.onboarding.impl

import com.manikant.valo.feature.alerts.api.AlertType
import com.manikant.valo.feature.onboarding.impl.flow.InMemoryOnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.steps.AlertChoicesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** O-13's per-type alert switches, stored where Alerts settings keeps them. */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertChoicesViewModelTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun scamWarningsStartOnTheFirstTimeOnly() = runTest {
        val alerts = FakeAlertPreferences()
        val store = InMemoryOnboardingStateStore()
        val first = AlertChoicesViewModel(alerts, store)
        assertEquals(setOf(AlertType.SCAMS), first.enabled.value)
        assertTrue(store.extras.first().alertDefaultsApplied)

        // The user turns it off; coming back to the step (or a restart) doesn't turn it on again.
        first.set(AlertType.SCAMS, on = false)
        val again = AlertChoicesViewModel(alerts, store)
        assertEquals(emptySet<AlertType>(), again.enabled.value)
    }

    @Test
    fun eachSwitchChangesOnlyItsOwnKind() = runTest {
        val alerts = FakeAlertPreferences(setOf(AlertType.REFUNDS))
        val vm = AlertChoicesViewModel(alerts, InMemoryOnboardingStateStore())
        assertEquals(setOf(AlertType.REFUNDS, AlertType.SCAMS), vm.enabled.value)

        vm.set(AlertType.DUES, on = true)
        vm.set(AlertType.REFUNDS, on = false)
        assertEquals(setOf(AlertType.DUES, AlertType.SCAMS), alerts.enabled.value)
        assertEquals(alerts.enabled.value, vm.enabled.value)
    }

    @Test
    fun theStepShowsEveryKindOnce() {
        assertEquals(AlertType.entries.toSet(), AlertChoicesViewModel.ORDER.toSet())
        assertEquals(AlertType.entries.size, AlertChoicesViewModel.ORDER.size)
    }
}

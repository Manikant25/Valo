package com.manikant.valo.feature.onboarding.impl

import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.datastore.OnboardingProgress
import com.manikant.valo.core.datastore.OnboardingStep
import com.manikant.valo.feature.onboarding.impl.flow.DataSource
import com.manikant.valo.feature.onboarding.impl.flow.InMemoryOnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingEvent
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingExtras
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingPath
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingViewModel
import com.manikant.valo.feature.onboarding.impl.flow.SourceAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private val sources = FakeSources(sms = true)

    private fun viewModel(
        prefs: FakePreferences = FakePreferences(),
        store: InMemoryOnboardingStateStore = InMemoryOnboardingStateStore(),
    ) = OnboardingViewModel(prefs, store, SourceAccess(sources::statuses))

    private fun at(step: OnboardingStep) = FakePreferences(AppPreferences(onboarding = OnboardingProgress(step)))

    @Test
    fun aFirstLaunchStartsAtLanguageAndEveryMoveIsSaved() {
        val prefs = FakePreferences()
        val vm = viewModel(prefs)
        assertEquals(OnboardingStep.Language, vm.state.value?.step)
        assertFalse(vm.state.value!!.canGoBack)

        vm.next()
        assertEquals(OnboardingStep.Welcome, vm.state.value?.step)
        assertEquals(OnboardingStep.Welcome, prefs.stored.value.onboarding.currentStep)
    }

    @Test
    fun aRestartResumesAtTheSavedStep() {
        val vm = viewModel(at(OnboardingStep.Import))
        assertEquals(OnboardingStep.Import, vm.state.value?.step)
        assertEquals(8 to 14, vm.state.value!!.position to vm.state.value!!.count)
    }

    @Test
    fun skipIsOnlyOfferedWhereTheRulesAllowIt() {
        val vm = viewModel(at(OnboardingStep.ConfirmAccounts))
        vm.skip()
        vm.skipRest()
        assertEquals(OnboardingStep.ConfirmAccounts, vm.state.value?.step)

        vm.next()
        assertEquals(OnboardingStep.ConfirmFacts, vm.state.value?.step)
        vm.skip()
        assertEquals(OnboardingStep.AboutYou, vm.state.value?.step)
        vm.skipRest()
        assertEquals(OnboardingStep.Done, vm.state.value?.step)
    }

    @Test
    fun appLockCanBeSkipped() {
        val vm = viewModel(at(OnboardingStep.AppLock))
        assertTrue(vm.state.value!!.canSkip)
        vm.skip()
        assertEquals(OnboardingStep.ModelSetup, vm.state.value?.step)
    }

    @Test
    fun backReturnsToThePreviousScreenAndLeavesTheAppOnTheFirst() {
        val vm = viewModel(at(OnboardingStep.PrivacyPromise))
        assertTrue(vm.back())
        assertEquals(OnboardingStep.Welcome, vm.state.value?.step)
        assertTrue(vm.back())
        assertFalse(vm.back())
        assertEquals(OnboardingStep.Language, vm.state.value?.step)
    }

    @Test
    fun permissionsAreAskedOnlyWhileAChosenSourceLacksAccess() = runTest {
        val store = InMemoryOnboardingStateStore()
        val vm = viewModel(at(OnboardingStep.DataSources), store)
        vm.next()
        assertEquals(OnboardingStep.Permissions, vm.state.value?.step)

        sources.smsAccess = true
        sources.notificationAccess = true
        val again = viewModel(at(OnboardingStep.DataSources), store)
        again.next()
        assertEquals(OnboardingStep.Import, again.state.value?.step)

        // A source the user turned off is never asked for.
        sources.smsAccess = false
        store.update { it.copy(sources = setOf(DataSource.Notifications, DataSource.Statements)) }
        val third = viewModel(at(OnboardingStep.DataSources), store)
        third.next()
        assertEquals(OnboardingStep.Import, third.state.value?.step)
    }

    @Test
    fun movingPhonesGoesThroughTheTransferToPermissionsAndDone() = runTest {
        val store = InMemoryOnboardingStateStore()
        val vm = viewModel(at(OnboardingStep.Welcome), store)
        vm.startMovingPhones()
        assertEquals(OnboardingPath.MovingPhones, store.extras.first().path)
        assertEquals(OnboardingStep.PrivacyPromise, vm.state.value?.step)
        vm.acceptTerms()
        assertTrue(store.extras.first().termsAccepted)
        assertEquals(OnboardingStep.AppLock, vm.state.value?.step)
        vm.next()
        assertEquals(OnboardingStep.Transfer, vm.state.value?.step)
        vm.next()
        assertEquals(OnboardingStep.Permissions, vm.state.value?.step)
        vm.next()
        assertEquals(OnboardingStep.Done, vm.state.value?.step)
    }

    @Test
    fun settingUpFreshFromTheTransferPicksUpAtTheBrain() = runTest {
        val store = InMemoryOnboardingStateStore(OnboardingExtras(path = OnboardingPath.MovingPhones))
        val vm = viewModel(at(OnboardingStep.Transfer), store)
        vm.switchToFresh()
        assertEquals(OnboardingPath.Fresh, store.extras.first().path)
        assertEquals(OnboardingStep.ModelSetup, vm.state.value?.step)
    }

    @Test
    fun finishingCompletesOnboardingForGoodAndQueuesTheTour() = runTest {
        val prefs = at(OnboardingStep.Done)
        val store = InMemoryOnboardingStateStore()
        val vm = viewModel(prefs, store)
        vm.finish()
        assertTrue(prefs.stored.value.onboarding.completed)
        assertTrue(store.extras.first().tourPending)
        assertEquals(OnboardingEvent.Finished, vm.events.first())
    }
}

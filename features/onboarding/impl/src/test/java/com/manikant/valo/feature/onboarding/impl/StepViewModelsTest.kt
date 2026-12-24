package com.manikant.valo.feature.onboarding.impl

import com.manikant.valo.ai.modelstore.DeviceTier
import com.manikant.valo.ai.modelstore.ModelSettings
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.model.Budget
import com.manikant.valo.core.model.CommitmentKind
import com.manikant.valo.core.model.ConfirmedCommitment
import com.manikant.valo.core.model.ConfirmedPayday
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.IncomeType
import com.manikant.valo.core.model.NotificationApp
import com.manikant.valo.core.model.UserProfile
import com.manikant.valo.core.model.WishStatus
import com.manikant.valo.domain.engines.RecurringKind
import com.manikant.valo.feature.onboarding.impl.flow.DataSource
import com.manikant.valo.feature.onboarding.impl.flow.InMemoryOnboardingStateStore
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingExtras
import com.manikant.valo.feature.onboarding.impl.flow.SourceAccess
import com.manikant.valo.feature.onboarding.impl.flow.TourStep
import com.manikant.valo.feature.onboarding.impl.flow.TourViewModel
import com.manikant.valo.feature.onboarding.impl.steps.AboutYouQuestion
import com.manikant.valo.feature.onboarding.impl.steps.AboutYouViewModel
import com.manikant.valo.feature.onboarding.impl.steps.BrainChoice
import com.manikant.valo.feature.onboarding.impl.steps.BrainViewModel
import com.manikant.valo.feature.onboarding.impl.steps.FactAnswer
import com.manikant.valo.feature.onboarding.impl.steps.NoticedFact
import com.manikant.valo.feature.onboarding.impl.steps.NoticedFacts
import com.manikant.valo.feature.onboarding.impl.steps.PermissionAsk
import com.manikant.valo.feature.onboarding.impl.steps.RegionViewModel
import com.manikant.valo.feature.onboarding.impl.steps.SourcesViewModel
import com.manikant.valo.feature.onboarding.impl.steps.answersFor
import com.manikant.valo.feature.onboarding.impl.steps.parseAmount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StepViewModelsTest {

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    // O-06 / O-07

    @Test
    fun thePlayBuildOffersNoSms() {
        val sources = FakeSources(sms = false)
        val vm =
            SourcesViewModel(SourceAccess(sources::statuses), InMemoryOnboardingStateStore(), FakeNotificationApps())
        assertEquals(listOf(DataSource.Notifications, DataSource.Statements), vm.state.value.rows.map { it.source })
        assertFalse(vm.state.value.directApkBuild)
        assertEquals(PermissionAsk.SystemSettings(DataSource.Notifications), vm.state.value.asking)
    }

    @Test
    fun turningASourceOffIsSavedAndItIsNotAskedFor() = runTest {
        val store = InMemoryOnboardingStateStore()
        val sources = FakeSources(sms = true)
        val vm = SourcesViewModel(SourceAccess(sources::statuses), store, FakeNotificationApps())
        assertEquals(PermissionAsk.Runtime(DataSource.Sms, listOf(FakeSources.READ_SMS)), vm.state.value.asking)

        vm.setEnabled(DataSource.Sms, false)
        assertEquals(setOf(DataSource.Notifications, DataSource.Statements), store.extras.first().sources)
        assertEquals(PermissionAsk.SystemSettings(DataSource.Notifications), vm.state.value.asking)
    }

    @Test
    fun aDeniedPermissionNeverBlocks() {
        val sources = FakeSources(sms = true)
        val vm =
            SourcesViewModel(SourceAccess(sources::statuses), InMemoryOnboardingStateStore(), FakeNotificationApps())

        vm.onRuntimeResult(DataSource.Sms, granted = false)
        assertEquals(setOf(DataSource.Sms), vm.state.value.declined)
        assertEquals(PermissionAsk.SystemSettings(DataSource.Notifications), vm.state.value.asking)

        // Back from system settings without turning access on, then "Not now".
        vm.refresh()
        assertEquals(PermissionAsk.SystemSettings(DataSource.Notifications), vm.state.value.asking)
        vm.decline(DataSource.Notifications)
        assertNull(vm.state.value.asking)
        assertEquals(setOf(DataSource.Sms, DataSource.Notifications), vm.state.value.declined)
    }

    @Test
    fun accessGrantedInSystemSettingsIsPickedUpOnReturn() {
        val sources = FakeSources(sms = true)
        val vm =
            SourcesViewModel(SourceAccess(sources::statuses), InMemoryOnboardingStateStore(), FakeNotificationApps())
        sources.smsAccess = true
        vm.onRuntimeResult(DataSource.Sms, granted = true)
        assertEquals(PermissionAsk.SystemSettings(DataSource.Notifications), vm.state.value.asking)
        sources.notificationAccess = true
        vm.refresh()
        assertNull(vm.state.value.asking)
        assertTrue(vm.state.value.declined.isEmpty())
    }

    @Test
    fun onceNotificationAccessIsGrantedTheUserChoosesWhoseNotificationsAreRead() {
        val sources = FakeSources(sms = false)
        val apps = FakeNotificationApps(
            NotificationApp("com.example.kestrelbank", "Kestrel Bank", known = true, read = true),
            NotificationApp("com.example.chat", "Chat", known = false, read = false),
        )
        val vm = SourcesViewModel(SourceAccess(sources::statuses), InMemoryOnboardingStateStore(), apps)
        assertFalse("no list before access", vm.state.value.choosingApps)

        sources.notificationAccess = true
        vm.refresh()
        assertNull(vm.state.value.asking)
        assertTrue(vm.state.value.choosingApps)
        assertEquals(2, vm.state.value.notificationApps.size)

        vm.setAppRead("com.example.kestrelbank", read = false)
        vm.setAppRead("com.example.chat", read = true)
        assertEquals(
            listOf(false, true),
            vm.state.value.notificationApps.map { it.read },
        )
    }

    @Test
    fun noAppListWhenNotificationsAreNotChosen() = runTest {
        val sources = FakeSources(sms = false, notificationAccess = true)
        val store = InMemoryOnboardingStateStore()
        val vm = SourcesViewModel(SourceAccess(sources::statuses), store, FakeNotificationApps())
        assertTrue(vm.state.value.choosingApps)
        vm.setEnabled(DataSource.Notifications, false)
        assertFalse(vm.state.value.choosingApps)
    }

    // O-01

    @Test
    fun theHomeCurrencyFollowsTheFirstCountryUntilPicked() = runTest {
        val prefs = FakePreferences()
        val profile = FakeProfile()
        val vm = RegionViewModel(FakeRegions(suggested = listOf("BB")), prefs, profile)
        assertEquals(listOf("BB"), vm.state.value.chosen)
        assertEquals(Currency.GBP, vm.state.value.currency)

        vm.toggleCountry("BB")
        assertEquals(Currency.USD, vm.state.value.currency)
        vm.toggleCountry("AA")
        assertEquals(Currency.EUR, vm.state.value.currency)

        vm.pickCurrency(Currency.USD)
        vm.toggleCountry("BB")
        assertEquals(Currency.USD, vm.state.value.currency)

        vm.save()
        assertEquals(setOf("aa-pack"), prefs.stored.value.regionPacks)
        assertEquals(Currency.USD, prefs.stored.value.homeCurrency)
        assertEquals(listOf("AA", "BB"), profile.stored.value.bankingCountries)
    }

    @Test
    fun savedCountriesComeBackAfterARestart() {
        val profile = FakeProfile(UserProfile(bankingCountries = listOf("AA", "BB")))
        val vm = RegionViewModel(FakeRegions(), FakePreferences(), profile)
        assertEquals(listOf("AA", "BB"), vm.state.value.chosen)
    }

    // O-05

    @Test
    fun downloadStartsTheStoreOnMobileDataOnlyWhenAllowed() {
        val store = FakeModelStore()
        val vm = BrainViewModel(store, UnconfinedTestDispatcher())
        assertEquals(DeviceTier.Supported, vm.state.value.tier)
        assertTrue(vm.state.value.capable)
        var moved = 0
        vm.choose(BrainChoice.Download) { moved++ }
        assertEquals(1, store.downloads)
        assertFalse(store.settings.value.allowMobileData)
        assertEquals(ModelState.Waiting(wifiOnly = true, downloadedBytes = 0), vm.state.value.model)

        val mobile = FakeModelStore()
        BrainViewModel(mobile, UnconfinedTestDispatcher()).apply {
            setWifiOnly(false)
            choose(BrainChoice.Download) { moved++ }
        }
        assertTrue(mobile.settings.value.allowMobileData)
        assertEquals(2, moved)
    }

    @Test
    fun laterChangesNothingAndLiteSwitchesToLiteMode() {
        val store = FakeModelStore()
        val vm = BrainViewModel(store, UnconfinedTestDispatcher())
        vm.choose(BrainChoice.Later) {}
        assertEquals(0, store.downloads)
        assertEquals(ModelSettings(), store.settings.value)
        vm.choose(BrainChoice.UseLite) {}
        assertTrue(store.settings.value.useLite)
        assertFalse(
            BrainViewModel(FakeModelStore(DeviceTier.Unsupported), UnconfinedTestDispatcher()).state.value.capable,
        )
    }

    // O-10

    @Test
    fun answersBecomeProfileFacts() {
        val payday = NoticedFact.Payday("payday:p", "Example Payer", 1, Money(200_000, Currency.EUR))
        val rent = Money(80_000, Currency.EUR)
        val bill = NoticedFact.Recurring("recurring:x:EUR", "x", "Landlord", RecurringKind.BILL, 5, rent)
        val emi = NoticedFact.Recurring(
            "recurring:y:EUR",
            "y",
            "Lender",
            RecurringKind.EMI,
            10,
            Money(30_000, Currency.EUR),
        )

        assertEquals(listOf(FactAnswer.Rent, FactAnswer.Family, FactAnswer.Other), answersFor(bill))
        assertEquals(listOf(FactAnswer.Yes, FactAnswer.No), answersFor(emi))

        var profile = NoticedFacts.apply(UserProfile.EMPTY, payday, FactAnswer.Yes)
        profile = NoticedFacts.apply(profile, bill, FactAnswer.Rent)
        profile = NoticedFacts.apply(profile, emi, FactAnswer.No)
        assertEquals(ConfirmedPayday("Example Payer", 1, Money(200_000, Currency.EUR)), profile.payday)
        assertEquals(
            listOf(ConfirmedCommitment("x", "Landlord", CommitmentKind.RENT, Money(80_000, Currency.EUR))),
            profile.commitments,
        )
        assertEquals(setOf("recurring:y:EUR"), profile.dismissedFacts)
    }

    // O-11

    @Test
    fun aboutYouSavesEachAnswerAndTheQuestionShowing() = runTest(UnconfinedTestDispatcher()) {
        val store = InMemoryOnboardingStateStore(OnboardingExtras(aboutYouQuestion = 1))
        val profile = FakeProfile()
        val vm = AboutYouViewModel(profile, store, LoadingPlan())
        backgroundScope.launch { vm.state.collect {} }
        assertEquals(AboutYouQuestion.Income, vm.state.value.question)

        vm.answer { it.copy(incomeType = IncomeType.SALARIED) }
        assertEquals(IncomeType.SALARIED, profile.stored.value.incomeType)

        assertTrue(vm.nextQuestion())
        assertEquals(2, store.extras.first().aboutYouQuestion)
        assertTrue(vm.previousQuestion())
        assertTrue(vm.previousQuestion())
        assertFalse(vm.previousQuestion())

        store.update { it.copy(aboutYouQuestion = AboutYouQuestion.entries.lastIndex) }
        assertFalse(vm.nextQuestion())
    }

    // Tour

    @Test
    fun theTourShowsOnceInOrder() = runTest(UnconfinedTestDispatcher()) {
        val store = InMemoryOnboardingStateStore(OnboardingExtras(tourPending = true))
        val vm = TourViewModel(store)
        backgroundScope.launch { vm.step.collect {} }
        assertEquals(TourStep.SafeToSpend, vm.step.value)
        vm.next()
        assertEquals(TourStep.Owed, vm.step.value)
        vm.next()
        assertEquals(TourStep.AskValo, vm.step.value)
        vm.next()
        assertNull(vm.step.value)
        assertFalse(store.extras.first().tourPending)
    }

    @Test
    fun amountsParseInTheCurrencysOwnDigits() {
        assertEquals(Money(150_050, Currency.EUR), parseAmount("1,500.50", Currency.EUR))
        assertNull(parseAmount("1.505", Currency.EUR))
        assertNull(parseAmount("0", Currency.EUR))
        assertNull(parseAmount("abc", Currency.EUR))
    }
}

/** A plan that never loads: the questions still work without it. */
private class LoadingPlan : PlanRepository {
    override val plan: StateFlow<PlanState> = MutableStateFlow(PlanState.Loading)

    override suspend fun saveGoal(goal: Goal) = Unit

    override suspend fun deleteGoal(id: String) = Unit

    override suspend fun addContribution(goalId: String, amount: Money) = Unit

    override suspend fun saveBudget(budget: Budget) = Unit

    override suspend fun deleteBudget(categoryId: String) = Unit

    override suspend fun addWish(name: String, price: Money, goalId: String?, status: WishStatus) = Unit

    override suspend fun decideWish(id: String, status: WishStatus) = Unit

    override suspend fun deleteWish(id: String) = Unit

    override fun today(): LocalDate = LocalDate(2026, 1, 15)
}

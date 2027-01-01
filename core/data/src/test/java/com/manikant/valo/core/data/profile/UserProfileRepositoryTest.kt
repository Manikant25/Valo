package com.manikant.valo.core.data.profile

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.database.InMemoryProfileStore
import com.manikant.valo.core.model.CommitmentKind
import com.manikant.valo.core.model.ConfirmedCommitment
import com.manikant.valo.core.model.ConfirmedPayday
import com.manikant.valo.core.model.HelpPriority
import com.manikant.valo.core.model.HomeSituation
import com.manikant.valo.core.model.Household
import com.manikant.valo.core.model.IncomeType
import com.manikant.valo.core.model.MoneyMonth
import com.manikant.valo.core.model.NudgeFrequency
import com.manikant.valo.core.model.NudgeSettings
import com.manikant.valo.core.model.NudgeStyle
import com.manikant.valo.core.model.UserProfile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UserProfileRepositoryTest {

    private val full = UserProfile(
        displayName = "Sam",
        bankingCountries = listOf("GB", "DE"),
        incomeType = IncomeType.IRREGULAR,
        moneyMonth = MoneyMonth.CALENDAR,
        household = Household.SUPPORTS_PARENTS,
        home = HomeSituation.RENT,
        helpPriorities = setOf(HelpPriority.STOP_OVERSPENDING, HelpPriority.AVOID_SCAMS),
        watchedCategories = setOf("food_delivery", "shopping"),
        safetyBuffer = Money(50_000, Currency.EUR),
        nudges = NudgeSettings(NudgeStyle.DIRECT, NudgeFrequency.WEEKLY_ONLY, 21 * 60, 7 * 60),
        payday = ConfirmedPayday("example payer", dayOfMonth = null, typicalAmount = Money(300_000, Currency.GBP)),
        commitments = listOf(ConfirmedCommitment("p1", "Landlord", CommitmentKind.RENT, Money(90_000, Currency.GBP))),
        dismissedFacts = setOf("fact-1"),
        ownNames = setOf("A MEHTA", "arjun.m@zenora"),
        notOwnNames = setOf("PRIYA MEHTA"),
    )

    @Test
    fun emptyStoreReadsAsTheEmptyProfile() = runTest {
        val repository = DefaultUserProfileRepository(InMemoryProfileStore())
        assertEquals(UserProfile.EMPTY, repository.current())
        assertEquals(UserProfile.EMPTY, repository.profile.first())
    }

    @Test
    fun everyFieldSurvivesARoundTrip() {
        assertEquals(full, UserProfileJson.decode(UserProfileJson.encode(full)))
    }

    @Test
    fun updatesApplyToTheStoredProfile() = runTest {
        val repository = DefaultUserProfileRepository(InMemoryProfileStore())
        repository.update { it.copy(displayName = "Sam") }
        repository.update { it.copy(incomeType = IncomeType.SALARIED) }
        val stored = repository.current()
        assertEquals("Sam", stored.displayName)
        assertEquals(MoneyMonth.PAYDAY_TO_PAYDAY, stored.effectiveMoneyMonth)
    }

    @Test
    fun forgetGoesBackToEmpty() = runTest {
        val repository = DefaultUserProfileRepository(InMemoryProfileStore())
        repository.update { full }
        repository.forget()
        assertEquals(UserProfile.EMPTY, repository.current())
    }

    @Test
    fun unknownValuesReadAsUnansweredAndBrokenJsonAsEmpty() {
        val profile = UserProfileJson.decode("""{"income":"astronaut","home":"rent","help":["where","fly"]}""")
        assertEquals(null, profile.incomeType)
        assertEquals(HomeSituation.RENT, profile.home)
        assertEquals(setOf(HelpPriority.SEE_WHERE_MONEY_GOES), profile.helpPriorities)
        assertEquals(UserProfile.EMPTY, UserProfileJson.decode("not json"))
    }
}

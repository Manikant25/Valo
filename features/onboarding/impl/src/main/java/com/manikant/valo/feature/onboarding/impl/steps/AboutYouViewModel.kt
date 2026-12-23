package com.manikant.valo.feature.onboarding.impl.steps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.model.UserProfile
import com.manikant.valo.domain.engines.Cadence
import com.manikant.valo.feature.onboarding.impl.flow.OnboardingStateStore
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** O-11's questions, one per card, in the spec's order. */
internal enum class AboutYouQuestion {
    Name,
    Income,
    MoneyMonth,
    Household,
    Home,
    Help,
    Watch,
    Buffer,
    Nudges,
}

internal data class AboutYouUiState(
    val question: AboutYouQuestion = AboutYouQuestion.Name,
    val index: Int = 0,
    val count: Int = AboutYouQuestion.entries.size,
    val profile: UserProfile = UserProfile.EMPTY,
    /** The user's top spending categories (last 90 days), to pre-fill "Spending to watch". */
    val topCategories: List<String> = emptyList(),
    val homeCurrency: Currency? = null,
    /** One month of the recurring payments Valo found, as the safety buffer's suggestion. */
    val suggestedBuffer: Money? = null,
)

/**
 * O-11 About you (APP_SPEC §4, §6): one question at a time, every one skippable. Each answer is
 * written to the profile as it is given, and the question showing is saved, so a restart reopens
 * the same card.
 */
internal class AboutYouViewModel(
    private val profile: UserProfileRepository,
    private val store: OnboardingStateStore,
    plan: PlanRepository,
) : ViewModel() {

    val state: StateFlow<AboutYouUiState> = combine(profile.profile, store.extras, plan.plan) { stored, extras, plan ->
        val index = extras.aboutYouQuestion.coerceIn(0, AboutYouQuestion.entries.lastIndex)
        val snapshot = (plan as? PlanState.Ready)?.snapshot
        AboutYouUiState(
            question = AboutYouQuestion.entries[index],
            index = index,
            profile = stored,
            topCategories = snapshot?.recentCategories.orEmpty().map { it.first }.take(TOP_CATEGORIES),
            homeCurrency = snapshot?.homeCurrency,
            suggestedBuffer = snapshot?.let { s ->
                s.recurring.filter { it.active && it.cadence is Cadence.Months }
                    .filter { it.expectedAmount.currency == s.homeCurrency }
                    .fold(Money.zero(s.homeCurrency)) { sum, series -> sum + series.expectedAmount }
                    .takeIf { it.minor > 0L }
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), AboutYouUiState())

    /** Saves an answer to the question showing. */
    fun answer(change: (UserProfile) -> UserProfile) {
        viewModelScope.launch { profile.update(change) }
    }

    /**
     * The next question ("Next" or "Skip this one"). Returns `false` after the last one: O-11 is
     * done and onboarding moves on.
     */
    fun nextQuestion(): Boolean {
        val index = state.value.index
        if (index >= AboutYouQuestion.entries.lastIndex) return false
        viewModelScope.launch { store.update { it.copy(aboutYouQuestion = index + 1) } }
        return true
    }

    /** The previous question; `false` on the first, so Back leaves O-11. */
    fun previousQuestion(): Boolean {
        val index = state.value.index
        if (index == 0) return false
        viewModelScope.launch { store.update { it.copy(aboutYouQuestion = index - 1) } }
        return true
    }

    private companion object {
        const val TOP_CATEGORIES = 3
        const val STOP_TIMEOUT_MILLIS = 5_000L
    }
}

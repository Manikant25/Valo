package com.manikant.valo.feature.onboarding.impl.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.model.HelpPriority
import com.manikant.valo.core.model.HomeSituation
import com.manikant.valo.core.model.Household
import com.manikant.valo.core.model.IncomeType
import com.manikant.valo.core.model.MoneyMonth
import com.manikant.valo.core.model.NudgeFrequency
import com.manikant.valo.core.model.NudgeStyle
import com.manikant.valo.core.model.UserProfile
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.AboutYouQuestion
import com.manikant.valo.feature.onboarding.impl.steps.AboutYouUiState
import com.manikant.valo.feature.onboarding.impl.steps.AboutYouViewModel
import com.manikant.valo.feature.onboarding.impl.steps.amountInput
import com.manikant.valo.feature.onboarding.impl.steps.parseAmount
import org.koin.compose.viewmodel.koinViewModel

/** O-11 About you: one question per card, chip answers, every question skippable. */
@Composable
internal fun AboutYouStep(onDone: () -> Unit) {
    val viewModel: AboutYouViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Back steps through the questions before it leaves O-11.
    BackHandler(enabled = state.index > 0) { viewModel.previousQuestion() }
    AboutYouContent(
        state = state,
        onAnswer = viewModel::answer,
        onNext = { if (!viewModel.nextQuestion()) onDone() },
    )
}

@Composable
internal fun AboutYouContent(
    state: AboutYouUiState,
    onAnswer: ((UserProfile) -> UserProfile) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val question = state.question
    StepLayout(
        title = stringResource(question.title),
        body = stringResource(R.string.onboarding_about_position, state.index + 1, state.count),
        primaryLabel = stringResource(R.string.onboarding_about_next),
        onPrimary = onNext,
        secondaryLabel = stringResource(R.string.onboarding_about_skip_question),
        onSecondary = onNext,
        modifier = modifier,
    ) {
        ValoCard { QuestionBody(question, state, onAnswer) }
        WhyValoAsks(question)
    }
}

@Composable
private fun QuestionBody(
    question: AboutYouQuestion,
    state: AboutYouUiState,
    onAnswer: ((UserProfile) -> UserProfile) -> Unit,
) {
    val profile = state.profile
    when (question) {
        AboutYouQuestion.Name -> NameQuestion(profile, onAnswer)

        AboutYouQuestion.Income -> ChipChoices(
            options = IncomeType.entries,
            selected = { it == profile.incomeType },
            label = { stringResource(it.label) },
            onClick = { choice -> onAnswer { it.copy(incomeType = choice) } },
        )

        AboutYouQuestion.MoneyMonth -> {
            ChipChoices(
                options = MoneyMonth.entries,
                selected = { it == profile.effectiveMoneyMonth },
                label = { stringResource(it.label) },
                onClick = { choice -> onAnswer { it.copy(moneyMonth = choice) } },
            )
            Note(stringResource(R.string.onboarding_month_payday_note))
        }

        AboutYouQuestion.Household -> ChipChoices(
            options = Household.entries,
            selected = { it == profile.household },
            label = { stringResource(it.label) },
            onClick = { choice -> onAnswer { it.copy(household = choice) } },
        )

        AboutYouQuestion.Home -> ChipChoices(
            options = HomeSituation.entries,
            selected = { it == profile.home },
            label = { stringResource(it.label) },
            onClick = { choice -> onAnswer { it.copy(home = choice) } },
        )

        AboutYouQuestion.Help -> ChipChoices(
            options = HelpPriority.entries,
            selected = { it in profile.helpPriorities },
            label = { stringResource(it.label) },
            onClick = { choice -> onAnswer { it.copy(helpPriorities = it.helpPriorities.toggle(choice)) } },
        )

        AboutYouQuestion.Watch -> WatchQuestion(state, onAnswer)

        AboutYouQuestion.Buffer -> BufferQuestion(state, onAnswer)

        AboutYouQuestion.Nudges -> NudgesQuestion(profile, onAnswer)
    }
}

@Composable
private fun NameQuestion(profile: UserProfile, onAnswer: ((UserProfile) -> UserProfile) -> Unit) {
    var name by rememberSaveable { mutableStateOf(profile.displayName.orEmpty()) }
    OutlinedTextField(
        value = name,
        onValueChange = { text ->
            name = text.take(MAX_NAME)
            onAnswer { it.copy(displayName = name.trim().ifEmpty { null }) }
        },
        label = { Text(stringResource(R.string.onboarding_q_name_hint)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun WatchQuestion(state: AboutYouUiState, onAnswer: ((UserProfile) -> UserProfile) -> Unit) {
    val profile = state.profile
    // Pre-filled with the user's top categories until they choose.
    val watched = profile.watchedCategories.ifEmpty { state.topCategories.filter { it in WATCHABLE }.toSet() }
    ChipChoices(
        options = (state.topCategories.filter { it in WATCHABLE } + WATCHABLE.keys).distinct(),
        selected = { it in watched },
        label = { stringResource(WATCHABLE.getValue(it)) },
        onClick = { category -> onAnswer { it.copy(watchedCategories = watched.toggle(category)) } },
    )
}

@Composable
private fun NudgesQuestion(profile: UserProfile, onAnswer: ((UserProfile) -> UserProfile) -> Unit) {
    ChipChoices(
        options = NudgeStyle.entries,
        selected = { it == profile.nudges.style },
        label = { stringResource(it.label) },
        onClick = { choice -> onAnswer { it.copy(nudges = it.nudges.copy(style = choice)) } },
    )
    SectionHeading(stringResource(R.string.onboarding_nudge_how_often))
    ChipChoices(
        options = NudgeFrequency.entries,
        selected = { it == profile.nudges.frequency },
        label = { stringResource(it.label) },
        onClick = { choice -> onAnswer { it.copy(nudges = it.nudges.copy(frequency = choice)) } },
    )
}

@Composable
private fun BufferQuestion(state: AboutYouUiState, onAnswer: ((UserProfile) -> UserProfile) -> Unit) {
    val currency = state.homeCurrency ?: state.profile.safetyBuffer?.currency ?: return
    var text by rememberSaveable { mutableStateOf(state.profile.safetyBuffer?.let(::amountInput).orEmpty()) }
    Note(stringResource(R.string.onboarding_q_buffer_body))
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            val amount = parseAmount(typed, currency)
            if (amount != null || typed.isBlank()) onAnswer { it.copy(safetyBuffer = amount) }
        },
        label = { Text(stringResource(R.string.onboarding_q_buffer_hint, currency.code)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    state.suggestedBuffer?.let { suggestion ->
        Note(stringResource(R.string.onboarding_q_buffer_suggested, formatted(suggestion)))
        TextButton(onClick = {
            text = amountInput(suggestion)
            onAnswer { it.copy(safetyBuffer = suggestion) }
        }) { Text(stringResource(R.string.onboarding_q_buffer_use)) }
    }
}

@Composable
private fun WhyValoAsks(question: AboutYouQuestion) {
    var open by rememberSaveable(question) { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text(stringResource(R.string.onboarding_about_why)) }
    if (open) Note(stringResource(question.why))
}

private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

private const val MAX_NAME = 40

/** Categories worth a pace alert, in the order offered after the user's own top ones. */
private val WATCHABLE: Map<String, Int> = linkedMapOf(
    "food_delivery" to R.string.onboarding_category_food_delivery,
    "shopping" to R.string.onboarding_category_shopping,
    "dining_out" to R.string.onboarding_category_dining_out,
    "travel" to R.string.onboarding_category_travel,
    "entertainment" to R.string.onboarding_category_entertainment,
    "subscriptions" to R.string.onboarding_category_subscriptions,
    "groceries" to R.string.onboarding_category_groceries,
    "transport" to R.string.onboarding_category_transport,
    "fuel" to R.string.onboarding_category_fuel,
)

private val AboutYouQuestion.title: Int
    get() = when (this) {
        AboutYouQuestion.Name -> R.string.onboarding_q_name
        AboutYouQuestion.Income -> R.string.onboarding_q_income
        AboutYouQuestion.MoneyMonth -> R.string.onboarding_q_month
        AboutYouQuestion.Household -> R.string.onboarding_q_household
        AboutYouQuestion.Home -> R.string.onboarding_q_home
        AboutYouQuestion.Help -> R.string.onboarding_q_help
        AboutYouQuestion.Watch -> R.string.onboarding_q_watch
        AboutYouQuestion.Buffer -> R.string.onboarding_q_buffer
        AboutYouQuestion.Nudges -> R.string.onboarding_q_nudges
    }

private val AboutYouQuestion.why: Int
    get() = when (this) {
        AboutYouQuestion.Name -> R.string.onboarding_q_name_why
        AboutYouQuestion.Income -> R.string.onboarding_q_income_why
        AboutYouQuestion.MoneyMonth -> R.string.onboarding_q_month_why
        AboutYouQuestion.Household -> R.string.onboarding_q_household_why
        AboutYouQuestion.Home -> R.string.onboarding_q_home_why
        AboutYouQuestion.Help -> R.string.onboarding_q_help_why
        AboutYouQuestion.Watch -> R.string.onboarding_q_watch_why
        AboutYouQuestion.Buffer -> R.string.onboarding_q_buffer_why
        AboutYouQuestion.Nudges -> R.string.onboarding_q_nudges_why
    }

private val IncomeType.label: Int
    get() = when (this) {
        IncomeType.SALARIED -> R.string.onboarding_income_salaried
        IncomeType.IRREGULAR -> R.string.onboarding_income_irregular
        IncomeType.BUSINESS -> R.string.onboarding_income_business
        IncomeType.STUDENT -> R.string.onboarding_income_student
        IncomeType.RETIRED -> R.string.onboarding_income_retired
        IncomeType.OTHER -> R.string.onboarding_income_other
    }

private val MoneyMonth.label: Int
    get() = when (this) {
        MoneyMonth.PAYDAY_TO_PAYDAY -> R.string.onboarding_month_payday
        MoneyMonth.CALENDAR -> R.string.onboarding_month_calendar
    }

private val Household.label: Int
    get() = when (this) {
        Household.JUST_ME -> R.string.onboarding_household_me
        Household.WITH_PARTNER -> R.string.onboarding_household_partner
        Household.FAMILY_WITH_KIDS -> R.string.onboarding_household_kids
        Household.SUPPORTS_PARENTS -> R.string.onboarding_household_parents
    }

private val HomeSituation.label: Int
    get() = when (this) {
        HomeSituation.RENT -> R.string.onboarding_home_rent
        HomeSituation.HOME_LOAN -> R.string.onboarding_home_loan
        HomeSituation.FAMILY_HOME -> R.string.onboarding_home_family
        HomeSituation.OTHER -> R.string.onboarding_home_other
    }

private val HelpPriority.label: Int
    get() = when (this) {
        HelpPriority.SEE_WHERE_MONEY_GOES -> R.string.onboarding_help_where
        HelpPriority.STOP_OVERSPENDING -> R.string.onboarding_help_overspending
        HelpPriority.SAVE_FOR_GOAL -> R.string.onboarding_help_goal
        HelpPriority.NEVER_MISS_BILL -> R.string.onboarding_help_bills
        HelpPriority.CONTROL_CARDS -> R.string.onboarding_help_cards
        HelpPriority.AVOID_SCAMS -> R.string.onboarding_help_scams
    }

private val NudgeStyle.label: Int
    get() = when (this) {
        NudgeStyle.GENTLE -> R.string.onboarding_nudge_gentle
        NudgeStyle.DIRECT -> R.string.onboarding_nudge_direct
    }

private val NudgeFrequency.label: Int
    get() = when (this) {
        NudgeFrequency.AS_IT_HAPPENS -> R.string.onboarding_nudge_live
        NudgeFrequency.DAILY_SUMMARY -> R.string.onboarding_nudge_daily
        NudgeFrequency.WEEKLY_ONLY -> R.string.onboarding_nudge_weekly
    }

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun AboutYouIncomePreview() {
    ValoPreviewTheme {
        AboutYouContent(
            state = AboutYouUiState(
                question = AboutYouQuestion.Income,
                index = 1,
                profile = UserProfile(incomeType = IncomeType.SALARIED),
            ),
            onAnswer = {},
            onNext = {},
        )
    }
}

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun AboutYouBufferPreview() {
    ValoPreviewTheme {
        AboutYouContent(
            state = AboutYouUiState(
                question = AboutYouQuestion.Buffer,
                index = 7,
                homeCurrency = Currency.EUR,
                suggestedBuffer = Money(120_000, Currency.EUR),
            ),
            onAnswer = {},
            onNext = {},
        )
    }
}

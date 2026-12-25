package com.manikant.valo.feature.plan.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.plan.AffordAnswer
import com.manikant.valo.core.data.plan.PlanSnapshot
import com.manikant.valo.core.data.plan.PlanState
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.domain.engines.Affordability
import com.manikant.valo.domain.engines.PayMethod
import com.manikant.valo.domain.engines.SafeToSpend

/**
 * P-07 Can I afford it? (APP_SPEC §8.4), the form version: no model, every number from the
 * engines. The amount (home currency by default), an optional item, how it'd be paid and an
 * optional goal give the new safe-to-spend, the goal delay, the card bill it lands on, and a
 * one-line verdict. It can go on the cooling-off list, or be logged as bought (Valo never pays).
 */
@Composable
internal fun AffordScreen(state: PlanState, goalId: String?, actions: AffordActions, onBack: () -> Unit) {
    ValoScaffold(title = stringResource(R.string.plan_afford_title), onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
                .testTag(AFFORD_TAG),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            when (state) {
                PlanState.Loading -> SkeletonCard(Modifier.fillMaxWidth(), lines = 6)
                is PlanState.Ready -> RisingColumn(ValoTheme.spacing.md) { AffordForm(state.snapshot, goalId, actions) }
            }
        }
    }
}

@Composable
private fun AffordForm(snapshot: PlanSnapshot, initialGoal: String?, actions: AffordActions) {
    val currencies = listOf(snapshot.homeCurrency, Currency.USD, Currency.EUR, Currency.GBP).distinct()
    var amountText by rememberSaveable { mutableStateOf("") }
    var currencyCode by rememberSaveable { mutableStateOf(snapshot.homeCurrency.code) }
    var item by rememberSaveable { mutableStateOf("") }
    var method by rememberSaveable { mutableStateOf(PayMethod.MONEY_HELD) }
    var cardId by rememberSaveable { mutableStateOf(snapshot.cards.firstOrNull()?.id) }
    var emiMonths by rememberSaveable { mutableIntStateOf(EMI_MONTHS.first()) }
    var goalId by rememberSaveable { mutableStateOf(initialGoal ?: snapshot.goals.firstOrNull()?.goal?.id) }
    var done by rememberSaveable { mutableStateOf<String?>(null) }

    val currency = currencies.firstOrNull { it.code == currencyCode } ?: snapshot.homeCurrency
    val price = parseAmount(amountText, currency)
    val answer by rememberComputed(snapshot, price, method, cardId, emiMonths, goalId) {
        price?.let { snapshot.afford(it, method, cardId, emiMonths, goalId) }
    }

    OutlinedTextField(
        value = amountText,
        onValueChange = {
            amountText = it
            done = null
        },
        label = { Text(stringResource(R.string.plan_amount_label, currency.symbol)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag(AFFORD_AMOUNT_TAG),
    )
    ChoiceChips(currencies, currency, { it.code }) { currencyCode = it.code }
    OutlinedTextField(
        value = item,
        onValueChange = { item = it.take(MAX_ITEM) },
        label = { Text(stringResource(R.string.plan_afford_item)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    PaymentChoice(snapshot, method, cardId, emiMonths, { method = it }, { cardId = it }, { emiMonths = it })
    if (snapshot.goals.isNotEmpty()) {
        Caption(stringResource(R.string.plan_afford_goal))
        val noGoal = stringResource(R.string.plan_afford_no_goal)
        val names = snapshot.goals.associate { it.goal.id to it.goal.name }
        ChoiceChips(listOf(null) + names.keys, goalId, { id -> id?.let(names::getValue) ?: noGoal }) { goalId = it }
    }

    val result = answer
    if (price != null && result != null) {
        AnswerCard(snapshot, result, goalId)
        if (result is AffordAnswer.Checked) {
            Decision(
                done = done,
                onCoolOff = {
                    actions.onCoolOff(item, price, goalId)
                    done = COOLED
                },
                onBuy = {
                    actions.onBuyAnyway(item, price, goalId)
                    done = BOUGHT
                },
                onOpenCoolingOff = actions.onOpenCoolingOff,
            )
        }
    }
}

/** How it'd be paid: from money held, on a card (which one), or in instalments (how many months). */
@Suppress("LongParameterList") // Each choice and its setter.
@Composable
private fun PaymentChoice(
    snapshot: PlanSnapshot,
    method: PayMethod,
    cardId: String?,
    emiMonths: Int,
    onMethod: (PayMethod) -> Unit,
    onCard: (String?) -> Unit,
    onEmiMonths: (Int) -> Unit,
) {
    Caption(stringResource(R.string.plan_afford_how))
    ChoiceChips(METHODS.map { it.first }, method, { stringResource(METHODS.toMap().getValue(it)) }, onSelect = onMethod)
    if (method == PayMethod.CARD && snapshot.cards.isNotEmpty()) {
        val labels = snapshot.cards.associate { it.id to it.label }
        ChoiceChips(labels.keys.toList(), cardId, { labels[it].orEmpty() }, onSelect = onCard)
    }
    if (method == PayMethod.EMI) {
        ChoiceChips(EMI_MONTHS, emiMonths, {
            pluralStringResource(R.plurals.plan_afford_emi_months, it, it)
        }, onSelect = onEmiMonths)
    }
}

/** "Add to cooling-off list" and "Buy anyway", then what was done. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Decision(done: String?, onCoolOff: () -> Unit, onBuy: () -> Unit, onOpenCoolingOff: () -> Unit) {
    if (done == null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            ValoButton(onClick = onCoolOff, modifier = Modifier.testTag(AFFORD_COOL_TAG)) {
                Text(stringResource(R.string.plan_afford_cool_off))
            }
            ValoOutlinedButton(onClick = onBuy, modifier = Modifier.testTag(AFFORD_BUY_TAG)) {
                Text(stringResource(R.string.plan_afford_buy_anyway))
            }
        }
    } else {
        Caption(
            stringResource(if (done == COOLED) R.string.plan_afford_cooled else R.string.plan_afford_bought),
            color = ValoTheme.colors.content.primary,
        )
        ValoOutlinedButton(onClick = onOpenCoolingOff) { Text(stringResource(R.string.plan_cooling_open)) }
    }
}

@Composable
private fun AnswerCard(snapshot: PlanSnapshot, answer: AffordAnswer, goalId: String?) {
    ValoCard(Modifier.fillMaxWidth().testTag(AFFORD_ANSWER_TAG)) {
        when (answer) {
            is AffordAnswer.NoSafeToSpend -> Caption(
                stringResource(
                    when (answer.reason) {
                        SafeToSpend.Reason.NO_PAYDAY -> R.string.plan_afford_no_payday
                        SafeToSpend.Reason.NO_BALANCE -> R.string.plan_afford_no_balance
                    },
                ),
                color = ValoTheme.colors.content.primary,
            )

            AffordAnswer.NoRate -> Caption(
                stringResource(R.string.plan_afford_no_rate),
                color = ValoTheme.colors.content.primary,
            )

            is AffordAnswer.Checked -> CheckedAnswer(snapshot, answer, goalId)
        }
    }
}

@Composable
private fun CheckedAnswer(snapshot: PlanSnapshot, answer: AffordAnswer.Checked, goalId: String?) {
    val check = answer.affordability
    StatusPill(
        stringResource(if (check.affordable) R.string.plan_afford_fits else R.string.plan_afford_short),
        if (check.affordable) StatusTone.Positive else StatusTone.Critical,
    )
    Text(
        verdict(check),
        style = ValoTheme.typography.bodyMd,
        modifier = Modifier.padding(vertical = ValoTheme.spacing.sm),
    )
    Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        if (check.price.currency != check.priceInHome.currency) {
            LabelAmountRow(stringResource(R.string.plan_afford_in_home), check.priceInHome)
        }
        check.emiMonthly?.let { LabelAmountRow(stringResource(R.string.plan_afford_emi_each), it) }
        LabelAmountRow(stringResource(R.string.plan_afford_per_day_now), check.perDayBefore)
        LabelAmountRow(stringResource(R.string.plan_afford_per_day_after), check.perDayAfter, emphasis = true)
        LabelAmountRow(stringResource(R.string.plan_afford_left_after, dayAndMonth(check.payday)), check.availableAfter)
    }
    val goal = snapshot.goals.firstOrNull { it.goal.id == goalId }?.goal
    if (goal != null) {
        Caption(
            goalImpactText(goal.name, answer.goalDelayDays),
            color = ValoTheme.colors.content.primary,
            modifier = Modifier.padding(top = ValoTheme.spacing.sm),
        )
    }
}

/** The one-line verdict, from the numbers only. */
@Composable
private fun verdict(check: Affordability): String {
    val due = check.cardDueDate
    return when {
        check.method == PayMethod.CARD && due != null && check.dueBeforePayday.isZero ->
            stringResource(R.string.plan_afford_verdict_card_later, fullDate(due))

        check.method == PayMethod.CARD && due != null -> stringResource(
            R.string.plan_afford_verdict_card_soon,
            fullDate(due),
        )

        check.method == PayMethod.CARD -> stringResource(R.string.plan_afford_verdict_card_unknown)

        !check.affordable -> stringResource(R.string.plan_afford_verdict_short)

        check.perDayAfter.isZero -> stringResource(R.string.plan_afford_verdict_tight)

        else -> stringResource(R.string.plan_afford_verdict_fits)
    }
}

private val METHODS = listOf(
    PayMethod.MONEY_HELD to R.string.plan_pay_held,
    PayMethod.CARD to R.string.plan_pay_card,
    PayMethod.EMI to R.string.plan_pay_emi,
)

private val EMI_MONTHS = listOf(3, 6, 9, 12)
private const val MAX_ITEM = 40
private const val COOLED = "cooled"
private const val BOUGHT = "bought"

internal const val AFFORD_TAG = "plan-afford-screen"
internal const val AFFORD_AMOUNT_TAG = "plan-afford-amount"
internal const val AFFORD_ANSWER_TAG = "plan-afford-answer"
internal const val AFFORD_COOL_TAG = "plan-afford-cool"
internal const val AFFORD_BUY_TAG = "plan-afford-buy"

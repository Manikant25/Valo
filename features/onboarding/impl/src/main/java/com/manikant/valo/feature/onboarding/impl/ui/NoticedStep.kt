package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.designsystem.component.LocalPrivacyMode
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.domain.engines.RecurringKind
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.FactAnswer
import com.manikant.valo.feature.onboarding.impl.steps.NoticedFact
import com.manikant.valo.feature.onboarding.impl.steps.NoticedViewModel
import com.manikant.valo.feature.onboarding.impl.steps.answersFor
import org.koin.compose.viewmodel.koinViewModel

/** O-10 Valo noticed. */
@Composable
internal fun NoticedStep(onContinue: () -> Unit) {
    val viewModel: NoticedViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    NoticedContent(facts = state.facts, onAnswer = viewModel::answer, onContinue = onContinue)
}

@Composable
internal fun NoticedContent(
    facts: List<NoticedFact>?,
    onAnswer: (NoticedFact, FactAnswer) -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StepLayout(
        title = stringResource(R.string.onboarding_noticed_title),
        body = stringResource(R.string.onboarding_noticed_body),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onPrimary = onContinue,
        modifier = modifier,
    ) {
        when {
            facts == null -> Unit

            facts.isEmpty() -> Note(stringResource(R.string.onboarding_noticed_none))

            else -> facts.forEach { fact ->
                ValoCard {
                    Text(factText(fact), style = ValoTheme.typography.bodyLg)
                    ChipChoices(
                        options = answersFor(fact),
                        selected = { false },
                        label = { stringResource(it.label) },
                        onClick = { onAnswer(fact, it) },
                    )
                }
            }
        }
    }
}

/** The fact in words, with its amount formatted (masked in privacy mode). */
@Composable
private fun factText(fact: NoticedFact): String {
    val amount = formatted(fact.amount)
    return when (fact) {
        is NoticedFact.Payday -> fact.day?.let {
            stringResource(R.string.onboarding_noticed_payday, amount, it, fact.payer)
        }
            ?: stringResource(R.string.onboarding_noticed_payday_month_end, amount, fact.payer)

        is NoticedFact.Recurring -> when (fact.kind) {
            RecurringKind.EMI -> stringResource(R.string.onboarding_noticed_emi, amount, fact.payee)
            RecurringKind.SUBSCRIPTION -> stringResource(R.string.onboarding_noticed_subscription, amount, fact.payee)
            RecurringKind.BILL -> stringResource(R.string.onboarding_noticed_bill, amount, fact.payee)
        }
    }
}

/** An amount inside a sentence: the full format, or the currency and dots in privacy mode. */
@Composable
internal fun formatted(amount: Money): String {
    val numbering = LocalNumberingStyle.current
    val hidden = LocalPrivacyMode.current
    return remember(amount, numbering, hidden) {
        if (hidden) "${amount.currency.symbol} ••••" else MoneyFormat.format(amount, numbering)
    }
}

private val FactAnswer.label: Int
    get() = when (this) {
        FactAnswer.Yes -> R.string.onboarding_answer_yes
        FactAnswer.No -> R.string.onboarding_answer_no
        FactAnswer.Rent -> R.string.onboarding_answer_rent
        FactAnswer.Family -> R.string.onboarding_answer_family
        FactAnswer.Other -> R.string.onboarding_answer_other
    }

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun NoticedPreview() {
    ValoPreviewTheme {
        NoticedContent(
            facts = listOf(
                NoticedFact.Payday("payday:p", "Example Employer", 1, Money(250_000, Currency.EUR)),
                NoticedFact.Recurring("r1", "p2", "Landlord", RecurringKind.BILL, 5, Money(90_000, Currency.EUR)),
                NoticedFact.Recurring("r2", "p3", "StreamCo", RecurringKind.SUBSCRIPTION, 12, Money(999, Currency.EUR)),
            ),
            onAnswer = { _, _ -> },
            onContinue = {},
        )
    }
}

@ValoPreviews
@Composable
private fun NoticedEmptyPreview() {
    ValoPreviewTheme { NoticedContent(facts = emptyList(), onAnswer = { _, _ -> }, onContinue = {}) }
}

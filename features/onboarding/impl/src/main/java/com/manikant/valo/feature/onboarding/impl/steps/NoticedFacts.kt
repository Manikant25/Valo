package com.manikant.valo.feature.onboarding.impl.steps

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CommitmentKind
import com.manikant.valo.core.model.ConfirmedCommitment
import com.manikant.valo.core.model.ConfirmedPayday
import com.manikant.valo.core.model.UserProfile
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.PaydayDetector
import com.manikant.valo.domain.engines.PaydayRule
import com.manikant.valo.domain.engines.RecurringEngine
import com.manikant.valo.domain.engines.RecurringKind
import kotlinx.datetime.LocalDate

/** One thing Valo noticed in the ledger (O-10), for the user to confirm with one tap. */
internal sealed interface NoticedFact {
    /** Stable across rebuilds, so a "No" is remembered ([UserProfile.dismissedFacts]). */
    val id: String
    val amount: Money

    /** Income from [payer] around [day] of the month (`null`: the month's last day). */
    data class Payday(override val id: String, val payer: String, val day: Int?, override val amount: Money) :
        NoticedFact

    /** A regular payment to [payee], of the engine's [kind]. */
    data class Recurring(
        override val id: String,
        val payeeId: String,
        val payee: String,
        val kind: RecurringKind,
        val day: Int?,
        override val amount: Money,
    ) : NoticedFact
}

/** The answers O-10 offers for a fact. */
internal enum class FactAnswer {
    Yes,
    No,
    Rent,
    Family,
    Other,
}

/** The answers shown for [fact]: a regular bill asks what it is for; the rest are yes or no. */
internal fun answersFor(fact: NoticedFact): List<FactAnswer> =
    if (fact is NoticedFact.Recurring && fact.kind == RecurringKind.BILL) {
        listOf(FactAnswer.Rent, FactAnswer.Family, FactAnswer.Other)
    } else {
        listOf(FactAnswer.Yes, FactAnswer.No)
    }

/**
 * What O-10 asks about, worked out by the engines from the ledger: the payday, then the active
 * recurring payments, largest first, at most [MAX_RECURRING]. Facts the user already answered
 * (confirmed or dismissed) aren't asked again.
 */
internal object NoticedFacts {

    const val MAX_RECURRING = 5

    fun from(
        snapshot: LedgerSnapshot,
        today: LocalDate,
        names: Map<String, String>,
        profile: UserProfile,
    ): List<NoticedFact> {
        val payday = PaydayDetector(snapshot).detect()?.let {
            NoticedFact.Payday(
                id = "payday:${it.payer}",
                payer = names[it.payer] ?: it.payer,
                day = (it.rule as? PaydayRule.DayOfMonth)?.day,
                amount = it.typicalAmount,
            )
        }
        val recurring = RecurringEngine(snapshot).recurring(today).active
            .sortedByDescending { snapshot.toHome(it.expectedAmount, today)?.minor ?: 0L }
            .take(MAX_RECURRING)
            .map {
                NoticedFact.Recurring(
                    id = "recurring:${it.payeeId}:${it.expectedAmount.currency.code}",
                    payeeId = it.payeeId,
                    payee = it.payeeName,
                    kind = it.kind,
                    day = it.nextExpected?.day,
                    amount = it.expectedAmount,
                )
            }
        val answered =
            profile.dismissedFacts +
                profile.commitments.map { "recurring:${it.payeeId}:${it.expectedAmount.currency.code}" } +
                listOfNotNull(profile.payday?.let { "payday:${it.payer}" })
        return (listOfNotNull(payday) + recurring).filter { it.id !in answered }
    }

    /** The profile after [answer] to [fact]: a confirmed fact becomes a profile fact, a "No" is remembered. */
    fun apply(profile: UserProfile, fact: NoticedFact, answer: FactAnswer): UserProfile {
        if (answer == FactAnswer.No) return profile.copy(dismissedFacts = profile.dismissedFacts + fact.id)
        return when (fact) {
            is NoticedFact.Payday -> profile.copy(
                payday = ConfirmedPayday(payer = fact.payer, dayOfMonth = fact.day, typicalAmount = fact.amount),
            )

            is NoticedFact.Recurring -> {
                val kind = when (answer) {
                    FactAnswer.Rent -> CommitmentKind.RENT
                    FactAnswer.Family -> CommitmentKind.FAMILY
                    FactAnswer.Other -> CommitmentKind.OTHER
                    else -> fact.kind.toCommitment()
                }
                val commitment = ConfirmedCommitment(fact.payeeId, fact.payee, kind, fact.amount)
                profile.copy(commitments = profile.commitments.filterNot { it.payeeId == fact.payeeId } + commitment)
            }
        }
    }

    private fun RecurringKind.toCommitment(): CommitmentKind = when (this) {
        RecurringKind.EMI -> CommitmentKind.EMI
        RecurringKind.SUBSCRIPTION -> CommitmentKind.SUBSCRIPTION
        RecurringKind.BILL -> CommitmentKind.BILL
    }
}

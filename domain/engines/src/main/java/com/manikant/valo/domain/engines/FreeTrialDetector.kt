package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** A plan that looks like a free trial: so far only a token charge from a subscriptions payee. */
data class FreeTrial(
    val payeeId: String,
    val payeeName: String,
    /** The day of the first token charge. */
    val startedOn: LocalDate,
    /** The token charge, as charged (₹1, €1). */
    val charge: Money,
    val instrumentId: String,
)

/**
 * Finds free trials that may turn into paid plans (APP_SPEC P-06): a payee in the subscriptions
 * category whose every charge so far is a token amount (at most [TOKEN_MAJOR] whole units, the
 * card or mandate check a trial starts with), the first within the last [WINDOW_DAYS] days. A
 * trial's length isn't in the ledger, so no date is promised for the first full charge; a payee
 * that has charged a full price before isn't a trial.
 */
class FreeTrialDetector(private val snapshot: LedgerSnapshot) {

    fun trials(today: LocalDate): List<FreeTrial> {
        val since = today.minus(WINDOW_DAYS, DateTimeUnit.DAY)
        return snapshot.transactions
            .filter { it.direction == Direction.DEBIT && it.kind == TxnKind.PURCHASE && snapshot.dateOf(it) <= today }
            .groupBy { Payees.key(it) }
            .mapNotNull { (payee, charges) -> payee?.let { trialOf(it, charges, since) } }
            .sortedWith(compareBy({ it.startedOn }, { it.payeeId }))
    }

    private fun trialOf(payee: String, charges: List<Transaction>, since: LocalDate): FreeTrial? {
        val first = charges.minBy { snapshot.dateOf(it) }
        val started = snapshot.dateOf(first)
        val isTrial = charges.any { it.categoryId == SUBSCRIPTIONS } && charges.all { isToken(it.amount) }
        return if (isTrial && started >= since) {
            FreeTrial(payee, Payees.name(first) ?: payee, started, first.amount, first.instrumentId)
        } else {
            null
        }
    }

    private fun isToken(amount: Money): Boolean = amount.minor <= TOKEN_MAJOR * amount.currency.minorPerMajor

    companion object {
        /** The largest charge, in whole units of its currency, that reads as a trial's check. */
        const val TOKEN_MAJOR = 2L

        /** How far back a trial's first charge may be: most trials last a week to a month. */
        const val WINDOW_DAYS = 45

        private const val SUBSCRIPTIONS = "subscriptions"
    }
}

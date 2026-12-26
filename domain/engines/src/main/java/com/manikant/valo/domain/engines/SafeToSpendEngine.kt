package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.InstrumentType
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus

/** Today's safe-to-spend, or why it can't be worked out. */
sealed interface SafeToSpend {
    val today: LocalDate

    /**
     * The H-02 breakdown: held − card and BNPL bills − other bills − goal savings − buffer =
     * [available], spread over [daysLeft] as [perDay].
     */
    data class Available(
        override val today: LocalDate,
        /** The next payday; the period runs from today up to the day before it. */
        val payday: LocalDate,
        /** Days from today to payday, today included and payday not. */
        val daysLeft: Int,
        /** Every bank account, UPI Lite, wallet and cash, known or not. */
        val balances: List<HeldBalance>,
        /** The known balances added up, in the home currency: what is really yours today. */
        val held: Money,
        /** Card and BNPL bills due before payday (and overdue ones), what is left to pay on them. */
        val cardBills: List<Due>,
        val cardBillsTotal: Money,
        /** EMIs, mandates, subscriptions and bills expected before payday from money held. */
        val bills: List<Due>,
        val billsTotal: Money,
        val goalSavings: Money,
        val buffer: Money,
        /** held − card bills − bills − goal savings − buffer; negative is a shortfall. */
        val available: Money,
        /** [available] ÷ [daysLeft], rounded down to whole major units; zero when nothing is available. */
        val perDay: Money,
    ) : SafeToSpend {
        /** Card bills and other bills before payday together. */
        val duesTotal: Money get() = cardBillsTotal + billsTotal

        /** Every instrument's balance is known; when not, [held] may be low. */
        val complete: Boolean get() = balances.all { it.balance != null }

        /** Known balances in another currency with no rate for today: left out of [held]. */
        val unconvertedBalances: List<HeldBalance> get() = balances.filter {
            it.balance != null &&
                it.homeBalance == null
        }

        /** Dues in another currency with no rate for today: left out of the dues totals. */
        val unconvertedDues: List<Due> get() = (cardBills + bills).filter { it.homeAmount == null }

        /**
         * Everything was converted to the home currency: no balance, due or transaction was left
         * out for want of an exchange rate.
         */
        val converted: Boolean
            get() = unconvertedBalances.isEmpty() && unconvertedDues.isEmpty() &&
                balances.all { it.unconverted.isEmpty() }

        /** Known balances with no rate for today, in their own currencies ([perCurrency]): left out of [held]. */
        val notConvertedBalances: List<Money> get() = perCurrency(unconvertedBalances.mapNotNull { it.balance })

        /** Dues with no rate for today, in their own currencies: left out of the dues totals. */
        val notConvertedDues: List<Money> get() = perCurrency(unconvertedDues.map { it.amount })

        /** Transactions left out of the balances for want of a rate, in their own currencies, credits positive. */
        val notConvertedMoves: List<Money> get() = perCurrency(balances.flatMap { it.notConverted })

        /**
         * [available] can't be relied on for want of exchange rates: a due or a debit was left out,
         * so it would read too high, or no known balance could be converted, so it would read as
         * if nothing were held. A balance with no rate beside others that converted only makes it
         * lower than it is, which is safe: that is still [Available] with [notConvertedBalances].
         */
        val incomplete: Boolean
            get() = notConvertedDues.isNotEmpty() ||
                notConvertedMoves.any { it.isNegative } ||
                (unconvertedBalances.isNotEmpty() && balances.none { it.balance != null && it.homeBalance != null })

        /** How much the dues and set-asides exceed what is held, when they do. */
        val shortfall: Money? get() = (-available).takeIf { available.isNegative }
    }

    /** Safe-to-spend can't be worked out; the [reason] says what is missing. */
    data class Unavailable(override val today: LocalDate, val reason: Reason) : SafeToSpend

    enum class Reason {
        /** No regular income was found or confirmed, so there's no payday to spread the money to. */
        NO_PAYDAY,

        /** No bank account's balance was ever reported. */
        NO_BALANCE,
    }
}

/**
 * *Safe-to-spend today* (PROJECT §2, APP_SPEC H-02, `get_safe_to_spend`): money that is really
 * yours, minus what has to be paid before the next payday, spread over the days left.
 *
 * 1. **Held:** the known balances of bank accounts, UPI Lite, wallets and cash at the end of
 *    today, from what the ledger holds so far ([HeldBalances]); an instrument with no known balance
 *    isn't counted ([SafeToSpend.Available.complete] says so). Card and BNPL limits are never
 *    money held.
 * 2. **Payday:** the next one after today ([Payday.nextAfter]); on payday itself, the following
 *    one. Without a payday there is no period to spread over, so the answer is
 *    [SafeToSpend.Reason.NO_PAYDAY]: nothing is guessed. Without any bank balance it is
 *    [SafeToSpend.Reason.NO_BALANCE].
 * 3. **Dues before payday** ([DuesEngine], from today to the day before payday, as seen today):
 *    card and BNPL bills, what is left to pay on their total due, overdue ones included; and EMIs,
 *    mandates, subscriptions and bills paid from money held. Recurring charges to a card are not
 *    subtracted: they reach the money held through a later card bill. Spending not yet billed
 *    isn't either; it is in *Owed*.
 * 4. **Set-asides:** the goal savings and the safety buffer: the caller passes them, or the
 *    user's [SetAsides] (what the goals still need this pay period, and the O-11 buffer).
 * 5. **Per day:** what is left ÷ days to payday (today included), rounded down to whole rupees so
 *    it never overstates; zero when nothing is left.
 *
 * Integer [Money] throughout, in the ledger's home currency: balances and dues in another
 * currency are converted at today's rate, and left out (and listed) when no rate is known
 * ([SafeToSpend.Available.converted]). When what was left out makes the number unreliable, it
 * says so ([SafeToSpend.Available.incomplete]) and callers show what is missing instead.
 */
class SafeToSpendEngine(private val snapshot: LedgerSnapshot) {

    fun today(
        today: LocalDate,
        payday: Payday?,
        anchors: List<BalanceAnchor> = emptyList(),
        goalSavings: Money = snapshot.zero(),
        buffer: Money = snapshot.zero(),
    ): SafeToSpend {
        val balances = HeldBalances(snapshot).at(today, anchors)
        val noBalance = balances.none { it.type == InstrumentType.BANK_ACCOUNT && it.balance != null }
        return when {
            payday == null -> SafeToSpend.Unavailable(today, SafeToSpend.Reason.NO_PAYDAY)
            noBalance -> SafeToSpend.Unavailable(today, SafeToSpend.Reason.NO_BALANCE)
            else -> available(today, payday, balances, goalSavings, buffer)
        }
    }

    /**
     * Today's safe-to-spend with the user's [setAsides]: the goals' savings still to put aside
     * this pay period and the safety buffer (#243 QA-16).
     */
    fun today(today: LocalDate, payday: Payday?, anchors: List<BalanceAnchor>, setAsides: SetAsides): SafeToSpend {
        val periodStart = payday?.lastOnOrBefore(today) ?: LocalDate(today.year, today.month, 1)
        return today(
            today = today,
            payday = payday,
            anchors = anchors,
            goalSavings = setAsides.goalSavings(snapshot, today, periodStart, anchors),
            buffer = setAsides.buffer(snapshot, today),
        )
    }

    private fun available(
        today: LocalDate,
        payday: Payday,
        balances: List<HeldBalance>,
        goalSavings: Money,
        buffer: Money,
    ): SafeToSpend.Available {
        val next = payday.nextAfter(today)
        val dues = DuesEngine(snapshot).upcoming(DateRange(today, next.minus(1, DateTimeUnit.DAY)), today).open
        val (cardBills, recurring) = dues.partition { it.kind == DueKind.CARD_BILL || it.kind == DueKind.BNPL_BILL }
        val bills = recurring.filter { it.fromMoneyHeld }
        val held = snapshot.total(balances.mapNotNull { it.homeBalance })
        val cardBillsTotal = snapshot.total(cardBills.mapNotNull { it.homeAmount })
        val billsTotal = snapshot.total(bills.mapNotNull { it.homeAmount })
        val available = held - cardBillsTotal - billsTotal - goalSavings - buffer
        val daysLeft = today.daysUntil(next)
        return SafeToSpend.Available(
            today = today,
            payday = next,
            daysLeft = daysLeft,
            balances = balances,
            held = held,
            cardBills = cardBills,
            cardBillsTotal = cardBillsTotal,
            bills = bills,
            billsTotal = billsTotal,
            goalSavings = goalSavings,
            buffer = buffer,
            available = available,
            perDay = perDay(available, daysLeft),
        )
    }

    private fun perDay(available: Money, days: Int): Money {
        if (available.minor <= 0L) return snapshot.zero()
        val exact = available.minor / days
        return Money(exact - exact % available.currency.minorPerMajor, available.currency)
    }
}

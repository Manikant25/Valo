package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Instrument
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus

/** How a purchase would be paid (APP_SPEC P-07); packs name these locally. */
enum class PayMethod {
    /** From money held: an instant transfer, a debit card, cash. */
    MONEY_HELD,

    /** On a credit card: it joins the card's next bill. */
    CARD,

    /** In equal monthly instalments. */
    EMI,
}

/** Whether a purchase fits in safe-to-spend, and what it leaves. */
data class Affordability(
    val price: Money,
    /** [price] in the home currency at today's rate. */
    val priceInHome: Money,
    val method: PayMethod,
    /** What comes out of money held before the next payday, in the home currency. */
    val dueBeforePayday: Money,
    val availableBefore: Money,
    val availableAfter: Money,
    val perDayBefore: Money,
    /** [availableAfter] over the days left, rounded down to whole units; zero when nothing is left. */
    val perDayAfter: Money,
    val daysLeft: Int,
    val payday: LocalDate,
    /** When a card purchase's bill is due; `null` for other methods, or when the card's dates aren't known. */
    val cardDueDate: LocalDate?,
    /** One instalment, rounded up to whole units; `null` unless paid by [PayMethod.EMI]. */
    val emiMonthly: Money?,
) {
    val affordable: Boolean get() = !availableAfter.isNegative
}

/**
 * "Can I afford it?" (PROJECT §7 `check_affordability`, APP_SPEC P-07), deterministic: what is
 * left of safe-to-spend until payday after a purchase, and per day.
 *
 * - **Money held:** the whole price comes out now.
 * - **Card:** the price joins the card's next bill. It counts against this cycle only when that
 *   bill falls due before payday; when the card's statement and due days aren't known it counts,
 *   so the answer is never too rosy.
 * - **EMI:** one instalment (the price over the months, rounded up, no interest assumed) counts
 *   against this cycle.
 */
class AffordabilityEngine(private val snapshot: LedgerSnapshot) {

    /** `null` when [price] has no exchange rate to the home currency today. */
    fun check(
        price: Money,
        safe: SafeToSpend.Available,
        method: PayMethod = PayMethod.MONEY_HELD,
        card: Instrument? = null,
        emiMonths: Int = 0,
    ): Affordability? {
        val inHome = snapshot.toHome(price, safe.today) ?: return null
        val cardDue = if (method == PayMethod.CARD) card?.let { nextDueDate(it, safe.today) } else null
        val emi = if (method == PayMethod.EMI) instalment(inHome, emiMonths) else null
        val due = when (method) {
            PayMethod.MONEY_HELD -> inHome
            PayMethod.CARD -> if (cardDue != null && cardDue >= safe.payday) snapshot.zero() else inHome
            PayMethod.EMI -> checkNotNull(emi)
        }
        val after = safe.available - due
        return Affordability(
            price = price,
            priceInHome = inHome,
            method = method,
            dueBeforePayday = due,
            availableBefore = safe.available,
            availableAfter = after,
            perDayBefore = safe.perDay,
            perDayAfter = perDay(after, safe.daysLeft),
            daysLeft = safe.daysLeft,
            payday = safe.payday,
            cardDueDate = cardDue,
            emiMonthly = emi,
        )
    }

    private fun instalment(price: Money, months: Int): Money {
        require(months > 0) { "an EMI needs at least one month: $months" }
        val perMajor = price.currency.minorPerMajor
        val each = -Math.floorDiv(-price.minor, months.toLong())
        return Money(-Math.floorDiv(-each, perMajor) * perMajor, price.currency)
    }

    companion object {
        /** [left] over [days], rounded down to whole units; zero when nothing is left. */
        fun perDay(left: Money, days: Int): Money {
            if (left.isNegative || left.isZero || days <= 0) return Money.zero(left.currency)
            val perMajor = left.currency.minorPerMajor
            return Money(left.minor / days / perMajor * perMajor, left.currency)
        }

        /**
         * When a purchase made on [today] is due: its statement is the next statement day on or
         * after today, and the bill is due on the first due day after that. `null` when the card's
         * days aren't known.
         */
        fun nextDueDate(card: Instrument, today: LocalDate): LocalDate? {
            val statementDay = card.statementDay
            val dueDay = card.dueDay
            if (statementDay == null || dueDay == null) return null
            val statement = nextOnDay(today, statementDay, inclusive = true)
            return nextOnDay(statement, dueDay, inclusive = false)
        }

        /** The first date from [from] (itself when [inclusive]) that falls on [day] of its month, or its last day. */
        private fun nextOnDay(from: LocalDate, day: Int, inclusive: Boolean): LocalDate {
            val thisMonth = onDay(from, day)
            return if (thisMonth > from || (inclusive && thisMonth == from)) {
                thisMonth
            } else {
                onDay(LocalDate(from.year, from.month, 1).plus(1, DateTimeUnit.MONTH), day)
            }
        }

        private fun onDay(inMonth: LocalDate, day: Int): LocalDate =
            LocalDate(inMonth.year, inMonth.month, minOf(day, DateRange.lastDayOfMonth(inMonth).day))
    }
}

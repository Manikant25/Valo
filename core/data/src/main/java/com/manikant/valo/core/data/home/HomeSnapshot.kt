package com.manikant.valo.core.data.home

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.SpendChannel
import com.manikant.valo.domain.engines.TrendsView
import kotlinx.datetime.LocalDate

/** What Home shows: nothing read yet, nothing to show, or the money map. */
sealed interface HomeState {
    /** The stored ledger hasn't been read yet. */
    data object Loading : HomeState

    /** The ledger has no transactions. */
    data object Empty : HomeState

    data class Ready(val snapshot: HomeSnapshot) : HomeState
}

/**
 * The money map (H-01) for one period, worked out from the ledger by the engines: Spent by channel
 * and category, what the cards and BNPL accounts are owed, the money the user holds ("really
 * yours") and how much of the spending is accounted for.
 */
data class HomeSnapshot(
    /** From the 1st of the month to today, or the whole latest month with data. */
    val period: DateRange,
    /**
     * `true` when [period] is this month so far; `false` when nothing happened this month yet and
     * Home shows the latest month that has transactions.
     */
    val isCurrentMonth: Boolean,
    val spent: SpentSummary,
    val owed: OwedSummary,
    val reallyYours: ReallyYours,
    val coverage: CoverageSummary,
    /** Money that left without being spent: invested, and moved to the user's other accounts (#294). */
    val notSpent: NotSpentSummary = NotSpentSummary.NONE,
    /** A person the user paid who may be the user themselves: Home asks "Is <name> you?" (#294). */
    val ownNameQuestion: OwnNameAsk? = null,
    /**
     * Trends in the user's spending as of the period's last day
     * ([com.manikant.valo.domain.engines.TrendEngine]): Home's Trends card and the Trends page.
     * `null` when [period] isn't this month so far.
     */
    val trends: TrendsView? = null,
)

/** "Is [name] you?": [payments] payments to this name, [sent] in all, in the first one's currency. */
data class OwnNameAsk(val name: String, val sent: Money, val payments: Int)

/**
 * What left in the period without being spent (#294): put into investments, and moved to the
 * user's own accounts at banks Valo doesn't read. Each is `null` when there was none.
 */
data class NotSpentSummary(val invested: Money?, val movedOut: Money?) {
    companion object {
        val NONE = NotSpentSummary(invested = null, movedOut = null)
    }
}

/** *Spent* in the period. */
data class SpentSummary(
    val total: Money,
    /** Channels with spending, largest first. */
    val byChannel: List<ChannelSpend>,
    /** Categories with a non-zero total, largest first. */
    val byCategory: List<CategorySpend>,
    val transactionCount: Int,
    /**
     * Spending with no exchange rate to the home currency, one amount per currency in its own
     * currency (H-01: "Not counted: … without a rate"). Left out of every amount above.
     */
    val notCounted: List<Money> = emptyList(),
    /** Spends and refunds in [notCounted]. */
    val notCountedCount: Int = 0,
    /**
     * Refunds in [total] for purchases made before [HomeSnapshot.period] (or never seen), as a
     * positive amount: Home says so, so a total they push below zero isn't a bare negative
     * (#243 QA-07). `null` when there are none.
     */
    val earlierRefunds: Money? = null,
) {
    /** Nothing could be converted: [total] is no measure of the spending, [notCounted] is. */
    val countedNothing: Boolean get() = transactionCount == 0 && notCounted.isNotEmpty()
}

data class ChannelSpend(val channel: SpendChannel, val amount: Money)

/** [categoryId] is the ledger's category id (`dining_out`), or `other` for anything uncategorised. */
data class CategorySpend(val categoryId: String, val amount: Money)

/** One card, BNPL account or place money is held, as Home names it. */
data class InstrumentRef(
    val instrumentId: String,
    val type: InstrumentType,
    /** The issuer as the user knows it; `null` for cash or when unknown. */
    val issuer: String?,
    val last4: String?,
    /** The instrument's name ("Kestrel A/c ••8367"); `null` for cash the ledger never named. */
    val label: String?,
)

/**
 * *Owed* at the end of the period; [total] leaves out the accounts whose amount isn't known yet,
 * and the amounts with no exchange rate ([notCounted], per currency in its own currency).
 */
data class OwedSummary(val total: Money, val accounts: List<OwedAccount>, val notCounted: List<Money> = emptyList()) {
    /** Nothing owed could be converted: [total] is no measure, [notCounted] is. */
    val countedNothing: Boolean get() = notCounted.isNotEmpty() && accounts.all { it.countedNothing }

    /** Accounts whose amount owed isn't known yet. */
    val notKnown: List<OwedAccount> get() = accounts.filter { it.outstanding == null }

    /** The unpaid bill due soonest, which Home highlights. */
    val nearestDue: OwedAccount?
        get() = accounts
            .mapNotNull { account ->
                account.bill?.takeIf { it.status == BillStatus.DUE }?.let { account to it.dueDate }
            }
            .minByOrNull { it.second }
            ?.first
}

data class OwedAccount(
    val instrument: InstrumentRef,
    /**
     * Owed at the end of the period; negative is a credit balance. `null` when it is not known yet:
     * no statement anchors the account and what was captured comes out in credit, which is most
     * often a bill paid for spending from before Valo started reading.
     */
    val outstanding: Money?,
    /** The latest bill, when the ledger knows one. */
    val bill: Bill?,
    /** `false` when no statement anchors the balance, so the opening was assumed to be zero. */
    val anchored: Boolean,
    /** What it owes with no exchange rate, per currency in its own currency: left out of [outstanding]. */
    val notCounted: List<Money> = emptyList(),
) {
    /** All it owes is in [notCounted]: [outstanding] counted nothing. */
    val countedNothing: Boolean get() = notCounted.isNotEmpty() && outstanding?.isZero != false
}

/** The latest statement of a card or BNPL account. */
data class Bill(
    val dueDate: LocalDate,
    val totalDue: Money?,
    /** What is still unpaid on it (never below zero); `null` when the bill's total isn't known. */
    val unpaid: Money?,
    val status: BillStatus,
)

enum class BillStatus { DUE, OVERDUE, PAID }

/**
 * "Really yours": the money the user holds at the end of the period, in bank accounts, UPI Lite,
 * wallets and cash. Card and BNPL dues are not taken off here; safe-to-spend does that.
 */
data class ReallyYours(
    /** The sum of the balances that are known and could be converted to the home currency. */
    val total: Money,
    val holdings: List<Holding>,
    /** Known balances with no exchange rate, per currency in its own currency: left out of [total]. */
    val notCounted: List<Money> = emptyList(),
) {
    /** No known balance could be converted: [total] is no measure of the money held, [notCounted] is. */
    val countedNothing: Boolean get() = notCounted.isNotEmpty() && holdings.none { it.counted }

    /** Places whose balance Valo doesn't know yet; [total] leaves them out. */
    val unknown: List<Holding> get() = holdings.filter { it.balance == null }

    /** Every balance is known and none is an estimate. */
    val exact: Boolean get() = holdings.all { it.balance != null && it.exact }
}

data class Holding(
    val instrument: InstrumentRef,
    /** `null` when no balance message, statement or count gives one. */
    val balance: Money?,
    /**
     * `false` for cash, UPI Lite and wallets walked forward from an older balance: unlogged spends
     * since then would make it lower.
     */
    val exact: Boolean,
    /** [balance] went into the total: it is known, and in the home currency or converted to it. */
    val counted: Boolean = balance != null,
)

/** The coverage meter (H-03). */
data class CoverageSummary(
    /** Spending accounted for, 0–100. */
    val percent: Int,
    val spent: Money,
    val unexplained: Money,
    /** The balances at both ends of the period were known everywhere; otherwise an estimate. */
    val exact: Boolean,
    /** Cash, UPI Lite and wallets with money in them that nobody said was spent on what; largest first. */
    val unexplainedItems: List<UnexplainedItem>,
    /** Spending with no exchange rate, per currency in its own currency: not accounted for ([percent] says so). */
    val notConverted: List<Money> = emptyList(),
)

data class UnexplainedItem(
    val instrument: InstrumentRef,
    /** Put in during the period: ATM withdrawals, top-ups. */
    val loaded: Money,
    /** Spends from it that a message, statement or the user logged. */
    val logged: Money,
    val unexplained: Money,
    val exact: Boolean,
)

package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind

/** How money left, as the Home screen's channel bars show it. */
enum class SpendChannel {
    CREDIT_CARD,
    BNPL,

    /** Bank transfers and UPI from an account. */
    ACCOUNT,
    DEBIT_CARD,
    UPI_LITE_WALLET,
    CASH,
    ;

    companion object {
        /** The channel of a payment from an instrument of [type]; an unknown instrument is an account. */
        fun of(type: InstrumentType?): SpendChannel = when (type) {
            InstrumentType.CREDIT_CARD -> CREDIT_CARD
            InstrumentType.BNPL -> BNPL
            InstrumentType.DEBIT_CARD -> DEBIT_CARD
            InstrumentType.UPI_LITE, InstrumentType.WALLET -> UPI_LITE_WALLET
            InstrumentType.CASH -> CASH
            InstrumentType.BANK_ACCOUNT, InstrumentType.UPI_HANDLE, null -> ACCOUNT
        }
    }
}

/** The *Spent* view of a range: money that left the money map, on the day it was spent. */
data class SpentView(
    val range: DateRange,
    /** Spending minus refunds. */
    val total: Money,
    /** Category id → spent; refunds are subtracted from the refunded purchase's category. */
    val byCategory: Map<String, Money>,
    val byInstrument: Map<String, Money>,
    val byChannel: Map<SpendChannel, Money>,
    /** Spends and refunds counted. */
    val transactionCount: Int,
    /** Spends and refunds in another currency with no known rate: left out of every total above. */
    val unconverted: List<String> = emptyList(),
    /**
     * What [unconverted] adds up to in its own currencies, spending minus refunds, one amount per
     * currency ([perCurrency]): the money [total] doesn't count. Never added to it.
     */
    val notConverted: List<Money> = emptyList(),
    /**
     * Refunds in [total] whose purchase isn't in this range (made before it, or never seen), in
     * the home currency; `null` when there are none. They can take [total] below zero, so a
     * screen or an answer says what they are instead of showing a bare negative (#243 QA-07).
     */
    val earlierRefunds: Money? = null,
)

/** The *Cash flow* view of a range: money in and out of bank accounts, UPI Lite, wallets and cash. */
data class CashFlowView(
    val range: DateRange,
    val moneyIn: Money,
    /** Spends from those instruments and card and BNPL bill payments, minus refunds to them. */
    val moneyOut: Money,
    val transactionCount: Int,
    /** Movements in another currency with no known rate: left out of every total above. */
    val unconverted: List<String> = emptyList(),
    /** What [moneyIn] left out for want of a rate, per currency in its own currency. */
    val notConvertedIn: List<Money> = emptyList(),
    /** What [moneyOut] left out for want of a rate (spends and bill payments minus refunds), per currency. */
    val notConvertedOut: List<Money> = emptyList(),
) {
    val net: Money get() = moneyIn - moneyOut
}

/**
 * Money that left in a range without being spent (#294): what the user put into investments,
 * and what they moved to their own accounts at banks Valo doesn't read (a transfer whose other
 * leg isn't in the ledger). Home and the chat show it beside *Spent*, never in it.
 */
data class NotSpentView(
    val range: DateRange,
    val invested: Money,
    val movedOut: Money,
    /** Investments and moves with no known rate, per currency in its own currency: left out of both. */
    val notConverted: List<Money> = emptyList(),
)

/**
 * The *Spent* and *Cash flow* views (PROJECT §6 rules):
 *
 * - **Spent:** purchases, EMIs, fees and interest charged, on any instrument, on the day they
 *   happen: a card purchase counts when it is made. A refund subtracts, on its own day, from the
 *   category of the purchase it refunds; refunds of purchases outside the range are also listed
 *   apart ([SpentView.earlierRefunds]), as they can take the total below zero. Income, moves
 *   between own instruments (transfers, bill payments, top-ups, ATM withdrawals), failed debits
 *   and their reversals never count.
 * - **Cash flow:** what came into and left the money the user holds (bank accounts and the cards
 *   that draw on them, UPI Lite, wallets, cash). In: income and interest earned. Out: purchases,
 *   EMIs, fees, interest and card or BNPL bill payments, minus refunds to those instruments. Card
 *   and BNPL spending shows up here on the day the bill is paid.
 *
 * Only what the ledger holds is counted: unlogged cash, UPI Lite and wallet spends are gaps, which
 * [CoverageEngine] reports instead of filling in.
 *
 * Amounts are in the ledger's home currency, each converted at its own day's rate; one with no
 * known rate is left out of the totals, listed in the view's `unconverted` ([LedgerSnapshot]) and
 * added up in its own currency (`notConverted`), so a screen or an answer can say what it left out.
 */
class SpendEngine(private val snapshot: LedgerSnapshot) {

    fun spent(range: DateRange): SpentView {
        val spends = snapshot.within(range).mapNotNull { txn -> signedSpend(txn)?.let { txn to it } }
        val converted = spends.map { (txn, amount) -> txn to snapshot.toHome(amount, snapshot.dateOf(txn)) }
        val counted = converted.mapNotNull { (txn, amount) -> amount?.let { txn to it } }
        val leftOut = converted.filter { it.second == null }.map { it.first.id }.toSet()
        return SpentView(
            range = range,
            total = snapshot.total(counted.map { it.second }),
            byCategory = sumBy(counted) { (txn, _) -> categoryOf(txn) },
            byInstrument = sumBy(counted) { (txn, _) -> txn.instrumentId },
            byChannel = sumBy(counted) { (txn, _) -> channelOf(txn) },
            transactionCount = counted.size,
            unconverted = converted.filter { it.second == null }.map { it.first.id },
            notConverted = perCurrency(spends.filter { (txn, _) -> txn.id in leftOut }.map { it.second }),
            earlierRefunds = earlierRefunds(counted, range),
        )
    }

    /** What the counted refunds of purchases outside [range] add up to, as a positive amount; `null` for none. */
    private fun earlierRefunds(counted: List<Pair<Transaction, Money>>, range: DateRange): Money? {
        val earlier = counted.filter { (txn, _) ->
            txn.kind == TxnKind.REFUND && snapshot.purchaseRefundedBy(txn)?.let { snapshot.dateOf(it) in range } != true
        }
        return if (earlier.isEmpty()) null else -snapshot.total(earlier.map { it.second })
    }

    /** What left in [range] without being spent: see [NotSpentView]. */
    fun notSpent(range: DateRange): NotSpentView {
        val debits = snapshot.within(range).filter { it.direction == Direction.DEBIT }
        val invested = snapshot.sumInHome(debits.filter { it.kind == TxnKind.INVESTMENT })
        val moved = snapshot.sumInHome(
            debits.filter { it.kind == TxnKind.INTERNAL_TRANSFER && snapshot.otherLegOf(it) == null },
        )
        return NotSpentView(range, invested.total, moved.total, perCurrency(invested.notConverted + moved.notConverted))
    }

    fun cashFlow(range: DateRange): CashFlowView {
        val held = snapshot.within(range).filter { snapshot.holdsMoney(it.instrumentId) }
        val moneyIn = snapshot.sumInHome(held.filter { it.direction == Direction.CREDIT && it.kind in EARNED })
        val out = snapshot.sumInHome(held.filter { it.direction == Direction.DEBIT && it.kind in PAID_OUT })
        val refunds = snapshot.sumInHome(held.filter { it.direction == Direction.CREDIT && it.kind == TxnKind.REFUND })
        return CashFlowView(
            range = range,
            moneyIn = moneyIn.total,
            moneyOut = out.total - refunds.total,
            transactionCount = moneyIn.counted.size + out.counted.size + refunds.counted.size,
            unconverted = moneyIn.unconvertedIds + out.unconvertedIds + refunds.unconvertedIds,
            notConvertedIn = moneyIn.notConverted,
            notConvertedOut = perCurrency(out.notConverted + refunds.notConverted.map { -it }),
        )
    }

    /**
     * What [txn] adds to *Spent*, in its own currency: positive for a spend, negative for a
     * refund, `null` if it isn't spending.
     */
    internal fun signedSpend(txn: Transaction): Money? = when {
        txn.direction == Direction.DEBIT && txn.kind in SPENDING -> txn.amount
        txn.direction == Direction.CREDIT && txn.kind == TxnKind.REFUND -> -txn.amount
        else -> null
    }

    /** A refund counts against the refunded purchase's category; anything uncategorised is "other". */
    fun categoryOf(txn: Transaction): String {
        val source = if (txn.kind == TxnKind.REFUND) snapshot.purchaseRefundedBy(txn) ?: txn else txn
        return source.categoryId ?: txn.categoryId ?: UNCATEGORIZED
    }

    private fun channelOf(txn: Transaction): SpendChannel = SpendChannel.of(snapshot.typeOf(txn))

    private fun <K> sumBy(
        counted: List<Pair<Transaction, Money>>,
        key: (Pair<Transaction, Money>) -> K,
    ): Map<K, Money> = counted.groupBy(key).mapValues { (_, items) -> snapshot.total(items.map { it.second }) }

    companion object {
        /** The v1 "other" category, for spends nothing categorised. */
        const val UNCATEGORIZED = "other"

        /** Debits that are spending wherever they happen. */
        val SPENDING = setOf(TxnKind.PURCHASE, TxnKind.EMI, TxnKind.FEE, TxnKind.INTEREST)

        private val EARNED = setOf(TxnKind.INCOME, TxnKind.INTEREST)
        private val PAID_OUT = SPENDING + TxnKind.CARD_BILL_PAYMENT
    }
}

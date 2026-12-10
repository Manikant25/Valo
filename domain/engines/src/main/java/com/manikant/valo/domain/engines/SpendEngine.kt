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
)

/** The *Cash flow* view of a range: money in and out of bank accounts, UPI Lite, wallets and cash. */
data class CashFlowView(
    val range: DateRange,
    val moneyIn: Money,
    /** Spends from those instruments and card and BNPL bill payments, minus refunds to them. */
    val moneyOut: Money,
    val transactionCount: Int,
) {
    val net: Money get() = moneyIn - moneyOut
}

/**
 * The *Spent* and *Cash flow* views (PROJECT §6 rules):
 *
 * - **Spent:** purchases, EMIs, fees and interest charged, on any instrument, on the day they
 *   happen: a card purchase counts when it is made. A refund subtracts, on its own day, from the
 *   category of the purchase it refunds. Income, moves between own instruments (transfers, bill
 *   payments, top-ups, ATM withdrawals), failed debits and their reversals never count.
 * - **Cash flow:** what came into and left the money the user holds (bank accounts and the cards
 *   that draw on them, UPI Lite, wallets, cash). In: income and interest earned. Out: purchases,
 *   EMIs, fees, interest and card or BNPL bill payments, minus refunds to those instruments. Card
 *   and BNPL spending shows up here on the day the bill is paid.
 *
 * Only what the ledger holds is counted: unlogged cash, UPI Lite and wallet spends are gaps, which
 * [CoverageEngine] reports instead of filling in.
 */
class SpendEngine(private val snapshot: LedgerSnapshot) {

    fun spent(range: DateRange): SpentView {
        val counted = snapshot.within(range).mapNotNull { txn -> signedSpend(txn)?.let { txn to it } }
        return SpentView(
            range = range,
            total = snapshot.total(counted.map { it.second }),
            byCategory = sumBy(counted) { (txn, _) -> categoryOf(txn) },
            byInstrument = sumBy(counted) { (txn, _) -> txn.instrumentId },
            byChannel = sumBy(counted) { (txn, _) -> channelOf(txn) },
            transactionCount = counted.size,
        )
    }

    fun cashFlow(range: DateRange): CashFlowView {
        val held = snapshot.within(range).filter { snapshot.holdsMoney(it.instrumentId) }
        val moneyIn = held.filter { it.direction == Direction.CREDIT && it.kind in EARNED }
        val out = held.filter { it.direction == Direction.DEBIT && it.kind in PAID_OUT }
        val refunds = held.filter { it.direction == Direction.CREDIT && it.kind == TxnKind.REFUND }
        return CashFlowView(
            range = range,
            moneyIn = snapshot.total(moneyIn.map { it.amount }),
            moneyOut = snapshot.total(out.map { it.amount }) - snapshot.total(refunds.map { it.amount }),
            transactionCount = moneyIn.size + out.size + refunds.size,
        )
    }

    /** What [txn] adds to *Spent*: positive for a spend, negative for a refund, `null` if it isn't spending. */
    internal fun signedSpend(txn: Transaction): Money? = when {
        txn.direction == Direction.DEBIT && txn.kind in SPENDING -> txn.amount
        txn.direction == Direction.CREDIT && txn.kind == TxnKind.REFUND -> -txn.amount
        else -> null
    }

    /** A refund counts against the refunded purchase's category; anything uncategorised is "other". */
    private fun categoryOf(txn: Transaction): String {
        val source = if (txn.kind == TxnKind.REFUND) snapshot.purchaseRefundedBy(txn) ?: txn else txn
        return source.categoryId ?: txn.categoryId ?: UNCATEGORIZED
    }

    private fun channelOf(txn: Transaction): SpendChannel = when (snapshot.typeOf(txn)) {
        InstrumentType.CREDIT_CARD -> SpendChannel.CREDIT_CARD
        InstrumentType.BNPL -> SpendChannel.BNPL
        InstrumentType.DEBIT_CARD -> SpendChannel.DEBIT_CARD
        InstrumentType.UPI_LITE, InstrumentType.WALLET -> SpendChannel.UPI_LITE_WALLET
        InstrumentType.CASH -> SpendChannel.CASH
        InstrumentType.BANK_ACCOUNT, InstrumentType.UPI_HANDLE, null -> SpendChannel.ACCOUNT
    }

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

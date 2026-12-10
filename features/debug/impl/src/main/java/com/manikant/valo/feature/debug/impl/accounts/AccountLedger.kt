package com.manikant.valo.feature.debug.impl.accounts

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.LedgerSnapshot

/** One transaction on an instrument with the balance after it. */
internal data class LedgerLine(
    val transaction: Transaction,
    val merchant: String?,
    val running: Money,
    /** The balance the message printed, when it printed one. */
    val printed: Money?,
) {
    /** `null` without a printed balance; `false` flags a missing or misread message before it. */
    val printedMatches: Boolean? get() = printed?.let { it == running }
}

/** An instrument's transactions with a running balance, oldest first. */
internal data class AccountLedger(
    val lines: List<LedgerLine>,
    /**
     * `true` when the running balance is pinned to the latest balance a message printed; else it
     * is the net movement since the first transaction (cards and BNPL: negative is owed).
     */
    val anchored: Boolean,
) {
    val balance: Money? get() = lines.lastOrNull()?.running

    companion object {
        /**
         * Failed payments and their reversals move no money, so they don't change the balance.
         * Card messages print the available limit rather than what is owed, so only accounts,
         * wallets and UPI Lite are pinned to a printed balance.
         */
        fun of(view: LedgerView, instrumentId: String): AccountLedger {
            val transactions = view.transactionsOn(instrumentId)
            val zero = Money.zero(transactions.firstOrNull()?.amount?.currency ?: Currency.INR)
            val cumulative = transactions.runningFold(zero) { total, txn -> total + txn.signedAmount(zero) }.drop(1)
            val liability = view.instrument(instrumentId)?.type in LedgerSnapshot.LIABILITIES
            val anchorIndex = if (liability) -1 else transactions.indexOfLast { it.balanceAfter != null }
            val offset = transactions.getOrNull(anchorIndex)?.balanceAfter?.let { it - cumulative[anchorIndex] } ?: zero
            val lines = transactions.mapIndexed { index, txn ->
                LedgerLine(
                    transaction = txn,
                    merchant = view.merchantNames[txn.id] ?: txn.counterparty,
                    running = cumulative[index] + offset,
                    printed = txn.balanceAfter.takeUnless { liability },
                )
            }
            return AccountLedger(lines, anchored = anchorIndex >= 0)
        }

        private fun Transaction.signedAmount(zero: Money): Money = when {
            kind == TxnKind.FAILED || kind == TxnKind.REVERSAL -> zero
            direction == Direction.CREDIT -> amount
            else -> -amount
        }
    }
}

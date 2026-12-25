package com.manikant.valo.core.data.home

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.data.pipeline.PipelineState
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.CoverageEngine
import com.manikant.valo.domain.engines.CoverageReport
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.perCurrency
import kotlinx.datetime.LocalDate

/**
 * "Really yours": what each bank account, UPI Lite, wallet and cash holds at the end of a day.
 *
 * - **Bank accounts:** the latest known balance (a message's "Avl Bal", or an imported statement's
 *   opening or closing balance) moved forward by every later transaction on the account and on the
 *   debit cards and UPI handles that draw on it. Without any known balance it is unknown.
 * - **Cash, UPI Lite and wallets:** spends from them often reach no message, so a balance is only
 *   exact when one is known for the end of that day ([BalanceAnchor]: a count, a balance message).
 *   An older one is moved forward by what was put in and what was logged as spent, and marked as
 *   an estimate (unlogged spends would make it lower). Without one it is unknown.
 *
 * Nothing is guessed: an unknown balance stays `null` and is left out of the total.
 */
internal class HoldingsCalculator(
    private val state: PipelineState,
    private val gapAnchors: List<BalanceAnchor>,
    private val refs: InstrumentRefs,
) {
    private val snapshot = state.ledger.snapshot

    /** [coverage] is the period's report: its outflows name every cash, UPI Lite and wallet instrument. */
    fun reallyYours(end: LocalDate, coverage: CoverageReport): ReallyYours {
        val accounts = snapshot.instruments.filter { it.type == InstrumentType.BANK_ACCOUNT }.map { account ->
            holding(refs.of(account.id, account.type), bankBalance(account, end), exact = true, end)
        }
        val gaps = coverage.outflows.map { outflow ->
            val (balance, exact) = gapBalance(outflow.instrumentId, end)
            holding(refs.of(outflow.instrumentId, outflow.type), balance, exact, end)
        }
        val holdings = accounts + gaps
        // Each balance in the home currency at the day's rate; one with no known rate is left out
        // of the total and shown in its own currency instead.
        val total = holdings.filter { it.counted }
            .mapNotNull { holding -> holding.balance?.let { snapshot.toHome(it, end) } }
            .sum(snapshot.homeCurrency)
        val notCounted = perCurrency(holdings.filter { !it.counted }.mapNotNull { it.balance })
        return ReallyYours(total = total, holdings = holdings, notCounted = notCounted)
    }

    /** A holding counts when its balance is known and has a rate into the home currency on [end]. */
    private fun holding(instrument: InstrumentRef, balance: Money?, exact: Boolean, end: LocalDate): Holding =
        Holding(instrument, balance, exact, counted = balance != null && snapshot.toHome(balance, end) != null)

    private fun bankBalance(account: Instrument, end: LocalDate): Money? {
        val family = setOf(account.id) + snapshot.instruments
            .filter { it.fundedBy == account.id && it.type in DRAWS_ON_ACCOUNT }
            .map { it.id }
        val moves = snapshot.transactions.withIndex()
            .filter { (_, txn) -> txn.instrumentId in family && snapshot.dateOf(txn) <= end }
            .sortedWith(compareBy({ it.value.occurredAt }, { it.index }))
            .map { it.value }
        val fromMessage = moves.indexOfLast { it.balanceAfter != null }
            .takeIf { it >= 0 }
            ?.let { index -> moves[index].balanceAfter?.let { KnownBalance(index + 1, it, fromStatement = false) } }
        val fromStatements = state.statements.filter { !it.rejected && it.instrumentId == account.id }.flatMap { st ->
            listOfNotNull(
                KnownBalance(
                    moves.count {
                        snapshot.dateOf(it) < st.periodStart
                    },
                    st.openingBalance,
                    fromStatement = true,
                )
                    .takeIf { st.periodStart <= end },
                KnownBalance(
                    moves.count {
                        snapshot.dateOf(it) <= st.periodEnd
                    },
                    st.closingBalance,
                    fromStatement = true,
                )
                    .takeIf { st.periodEnd <= end },
            )
        }
        val known = (listOfNotNull(fromMessage) + fromStatements)
            .maxWithOrNull(compareBy<KnownBalance> { it.after }.thenBy { it.fromStatement })
            ?: return null
        // Later moves in another currency are converted into the balance's; one with no known rate is left out.
        return moves.drop(known.after).filter { it.kind !in NEVER_MOVES }
            .mapNotNull { snapshot.convert(signed(it), known.balance.currency, snapshot.dateOf(it)) }
            .fold(known.balance) { total, amount -> total + amount }
    }

    /**
     * The balance after the first [after] transactions of an account, in time order. A statement's
     * closing balance wins a tie: lines only a statement reports (interest, fees) are stamped at a
     * nominal time of day, but the bank books them after that day's messages.
     */
    private data class KnownBalance(val after: Int, val balance: Money, val fromStatement: Boolean)

    /** The balance at the end of [end] and whether it is exact; `null` when nothing gives one. */
    private fun gapBalance(instrumentId: String, end: LocalDate): Pair<Money?, Boolean> {
        val dayAfter = DateRange.day(end).dayAfter
        val anchor = gapAnchors
            .filter { it.instrumentId == instrumentId && it.date <= dayAfter }
            .maxByOrNull { it.date }
        return when {
            anchor == null -> null to false

            anchor.date == dayAfter -> anchor.balance to true

            else -> {
                val since = CoverageEngine(snapshot).coverage(DateRange(anchor.date, end)).outflows
                    .firstOrNull { it.instrumentId == instrumentId }
                // The coverage engine reports in the home currency.
                val start = snapshot.toHome(anchor.balance, anchor.date)
                val change = since?.let { it.loaded - it.logged } ?: Money.zero(snapshot.homeCurrency)
                start?.plus(change) to false
            }
        }
    }

    private fun signed(txn: Transaction): Money = if (txn.direction == Direction.CREDIT) txn.amount else -txn.amount

    private companion object {
        /** Instruments whose payments come straight out of the account that funds them. */
        val DRAWS_ON_ACCOUNT = setOf(InstrumentType.DEBIT_CARD, InstrumentType.UPI_HANDLE)

        /** A failed debit never moved money, and its reversal only cancels it. */
        val NEVER_MOVES = setOf(TxnKind.FAILED, TxnKind.REVERSAL)
    }
}

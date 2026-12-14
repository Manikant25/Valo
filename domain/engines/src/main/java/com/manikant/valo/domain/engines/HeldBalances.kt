package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.Transaction
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.time.Duration.Companion.minutes

/** Where a held balance came from. */
enum class BalanceSource {
    /** The latest balance a message or statement line reported, moved on by later transactions. */
    REPORTED,

    /** A [BalanceAnchor] (a balance message, a cash count), moved on by later transactions. */
    ANCHOR,

    /** Nothing reported one: the balance isn't known and isn't counted. */
    UNKNOWN,
}

/** The money in one bank account, UPI Lite, wallet or cash at the end of a day. */
data class HeldBalance(
    val instrumentId: String,
    val type: InstrumentType,
    /** `null` when no balance was ever reported. */
    val balance: Money?,
    val source: BalanceSource,
    /** The day the balance it starts from was known. */
    val knownOn: LocalDate?,
)

/**
 * Balances of the instruments that hold money: bank accounts, UPI Lite, wallets and cash. Debit
 * cards and UPI handles hold nothing themselves; what they spend, and the balances their messages
 * report, are their account's.
 *
 * A balance at the end of a day starts from the most recent known one on or before it, a
 * transaction's reported balance ([Transaction.balanceAfter]) or a [BalanceAnchor] (known at the
 * start of its date; a reported balance on the same day or later wins), then adds every later
 * credit and subtracts every later debit up to that day (at the same moment, credits first, and
 * a debit up to a minute before a reported credit counts after it: an automatic top-up). A
 * failed debit counts: the bank took the money, and its reversal gives it back. An anchor dated
 * the day after counts as the day's closing balance.
 */
internal class HeldBalances(private val snapshot: LedgerSnapshot) {

    fun at(day: LocalDate, anchors: List<BalanceAnchor> = emptyList()): List<HeldBalance> =
        snapshot.instruments.filter { it.type in HOLDERS }.map { holder ->
            val family = setOf(holder.id) + snapshot.instruments
                .filter { it.fundedBy == holder.id && it.type in DRAWS_ON }.map { it.id }
            val own = snapshot.transactions.filter { it.instrumentId in family && snapshot.dateOf(it) <= day }
                // At the same moment credits come first: an automatic top-up lands before the payment it funds.
                .sortedWith(compareBy({ it.occurredAt }, { it.direction != Direction.CREDIT }))
            val reported = own.indexOfLast { it.balanceAfter != null }
            val reportedBalance = own.getOrNull(reported)?.balanceAfter
            val reportedOn = own.getOrNull(reported)?.let(snapshot::dateOf)
            val anchor = anchors.filter { it.instrumentId == holder.id && it.date <= day.plus(1, DateTimeUnit.DAY) }
                .maxByOrNull { it.date }
            when {
                reportedBalance != null && reportedOn != null && (anchor == null || reportedOn >= anchor.date) ->
                    HeldBalance(
                        holder.id,
                        holder.type,
                        reportedBalance + snapshot.total(after(own, reported).map(::signed)),
                        BalanceSource.REPORTED,
                        reportedOn,
                    )

                anchor != null -> HeldBalance(
                    holder.id,
                    holder.type,
                    anchor.balance + snapshot.total(own.filter { snapshot.dateOf(it) >= anchor.date }.map(::signed)),
                    BalanceSource.ANCHOR,
                    anchor.date,
                )

                else -> HeldBalance(holder.id, holder.type, null, BalanceSource.UNKNOWN, null)
            }
        }

    /**
     * What happened after the reported balance at [index]. A top-up's message can arrive a moment
     * after the payment it funded, though its balance comes before that payment: debits up to a
     * minute before a reported credit count as after it.
     */
    private fun after(own: List<Transaction>, index: Int): List<Transaction> {
        val reported = own[index]
        val funded = if (reported.direction != Direction.CREDIT) {
            emptyList()
        } else {
            own.subList(0, index).filter {
                it.direction == Direction.DEBIT && reported.occurredAt - it.occurredAt <= TOP_UP_LAG
            }
        }
        return funded + own.drop(index + 1)
    }

    private fun signed(txn: Transaction): Money = if (txn.direction == Direction.CREDIT) txn.amount else -txn.amount

    companion object {
        private val TOP_UP_LAG = 1.minutes

        val HOLDERS =
            setOf(InstrumentType.BANK_ACCOUNT, InstrumentType.UPI_LITE, InstrumentType.WALLET, InstrumentType.CASH)
        private val DRAWS_ON = setOf(InstrumentType.DEBIT_CARD, InstrumentType.UPI_HANDLE)
    }
}

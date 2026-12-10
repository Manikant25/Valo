package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.sum
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnLink
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * What the engines read: the reconciled ledger (one transaction per money movement, kinds settled,
 * links made) with merchants and categories filled in. The engines never change it; every total
 * is computed from it in integer [Money].
 */
data class LedgerSnapshot(
    val instruments: List<Instrument>,
    val transactions: List<Transaction>,
    val links: List<TxnLink>,
    val cycles: List<CardCycle> = emptyList(),
    val currency: Currency = Currency.INR,
    /** The user's time zone: days, months and ranges are read in it. */
    val zone: TimeZone = TimeZone.of("Asia/Kolkata"),
) {
    private val instrumentsById = instruments.associateBy { it.id }
    private val transactionsById = transactions.associateBy { it.id }

    /** Refund id → the purchase it refunds. */
    private val refunded: Map<String, String> =
        links.filter { it.linkType == LinkType.REFUND_OF }.associate { it.fromId to it.toId }

    /** Ids of transactions that are one leg of a transfer pair whose other leg was captured too. */
    internal val paired: Set<String> =
        links.filter { it.linkType == LinkType.TRANSFER_PAIR }.flatMap { listOf(it.fromId, it.toId) }.toSet()

    /** Transfer leg → the other leg. */
    internal val otherLeg: Map<String, String> = links.filter { it.linkType == LinkType.TRANSFER_PAIR }
        .flatMap { listOf(it.fromId to it.toId, it.toId to it.fromId) }.toMap()

    fun instrument(id: String): Instrument? = instrumentsById[id]

    fun transaction(id: String): Transaction? = transactionsById[id]

    fun typeOf(transaction: Transaction): InstrumentType? = instrumentsById[transaction.instrumentId]?.type

    /** A card or BNPL account: what it holds is owed. */
    fun isLiability(instrumentId: String): Boolean = instrumentsById[instrumentId]?.type in LIABILITIES

    /**
     * Money the user holds: bank accounts and the debit cards and UPI handles drawing on them, UPI
     * Lite, wallets and cash. A UPI handle on a RuPay credit card is the card's, so it isn't.
     * An instrument the ledger doesn't know is treated as an account.
     */
    fun holdsMoney(instrumentId: String): Boolean {
        val instrument = instrumentsById[instrumentId] ?: return true
        return when (instrument.type) {
            in LIABILITIES -> false
            InstrumentType.UPI_HANDLE, InstrumentType.DEBIT_CARD -> instrument.fundedBy?.let(::isLiability) != true
            else -> true
        }
    }

    /** The purchase a refund gives money back for, when the ledger linked one. */
    fun purchaseRefundedBy(refund: Transaction): Transaction? = refunded[refund.id]?.let(transactionsById::get)

    fun dateOf(transaction: Transaction): LocalDate = transaction.occurredAt.toLocalDateTime(zone).date

    /** Transactions dated inside [range], in ledger order. */
    fun within(range: DateRange): List<Transaction> = transactions.filter { dateOf(it) in range }

    internal fun zero(): Money = Money.zero(currency)

    internal fun total(amounts: Iterable<Money>): Money = amounts.sum(currency)

    companion object {
        val LIABILITIES = setOf(InstrumentType.CREDIT_CARD, InstrumentType.BNPL)

        /** Where unlogged spending hides: nothing reports a cash, UPI Lite or wallet payment for sure. */
        val GAP_TYPES = setOf(InstrumentType.CASH, InstrumentType.UPI_LITE, InstrumentType.WALLET)
    }
}

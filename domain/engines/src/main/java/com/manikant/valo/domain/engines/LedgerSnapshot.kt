package com.manikant.valo.domain.engines

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.fx.FxConverter
import com.manikant.valo.core.model.fx.FxRateSource
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * What the engines read: the reconciled ledger (one transaction per money movement, kinds settled,
 * links made) with merchants and categories filled in. The engines never change it; every total
 * is computed from it in integer [Money].
 *
 * **Currencies.** A ledger may hold amounts in several currencies (a dollar card, a euro account,
 * a foreign purchase on a rupee card). Every total is in [homeCurrency]: each amount is converted
 * on its own at the rate for the day it moved ([toHome]; balances and dues at the day they are
 * read for), then the converted amounts are added. An amount with no known rate is never treated
 * as worth the same in another currency: it is left out of the total, and the view that left it
 * out lists it, so the screens can say a total is missing something. A ledger in one currency
 * equal to [homeCurrency] needs no rates and gives exactly the totals it always did.
 */
data class LedgerSnapshot(
    val instruments: List<Instrument>,
    val transactions: List<Transaction>,
    val links: List<TxnLink>,
    val cycles: List<CardCycle> = emptyList(),
    /** The currency every total is in: the user's setting, by default their region's currency. */
    val homeCurrency: Currency,
    /** The user's time zone: days, months and ranges are read in it. */
    val zone: TimeZone = TimeZone.of("Asia/Kolkata"),
    /** Exchange rates for amounts not in [homeCurrency]; without any, those amounts are left out of totals. */
    val rates: FxRateSource = FxRateSource.NONE,
) {
    private val converter = FxConverter(homeCurrency, rates)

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

    /**
     * An account's bill payment whose card-side credit was never captured → the card or BNPL
     * account it paid: the one whose statement cycle the ledger matched it to (#243 QA-13). A
     * paired payment isn't here; its card-side credit already says it.
     */
    internal val paidFromAccount: Map<String, String> = run {
        val cycleCards = cycles.associate { "cycle:${it.instrumentId}:${it.statementDate}" to it.instrumentId }
        links.filter { it.linkType == LinkType.BILL_PAYMENT_FOR_CYCLE && it.fromId !in paired }
            .mapNotNull { link ->
                val card = cycleCards[link.toId] ?: return@mapNotNull null
                val payment = transactionsById[link.fromId] ?: return@mapNotNull null
                val fromAccount = payment.direction == Direction.DEBIT && !isLiability(payment.instrumentId)
                if (fromAccount && payment.kind == TxnKind.CARD_BILL_PAYMENT) payment.id to card else null
            }
            .toMap()
    }

    fun instrument(id: String): Instrument? = instrumentsById[id]

    /** The other leg of a transfer, bill payment or top-up, when the ledger captured and paired both. */
    fun otherLegOf(transaction: Transaction): Transaction? = otherLeg[transaction.id]?.let(transactionsById::get)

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

    /** [amount] in [homeCurrency] at [on]'s rate, or `null` when no rate is known. */
    fun toHome(amount: Money, on: LocalDate): Money? = converter.toHome(amount, on)

    /** [amount] in [to] at [on]'s rate, or `null` when no rate is known. */
    fun convert(amount: Money, to: Currency, on: LocalDate): Money? = converter.convert(amount, to, on)

    companion object {
        val LIABILITIES = setOf(InstrumentType.CREDIT_CARD, InstrumentType.BNPL)

        /** Where unlogged spending hides: nothing reports a cash, UPI Lite or wallet payment for sure. */
        val GAP_TYPES = setOf(InstrumentType.CASH, InstrumentType.UPI_LITE, InstrumentType.WALLET)
    }
}

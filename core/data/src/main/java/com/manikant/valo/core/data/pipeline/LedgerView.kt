package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.ledger.key

/**
 * The reconciled ledger with merchants and categories filled in, plus lookups for the screens
 * that follow a message to its transaction and on to the transactions it is linked with.
 */
data class LedgerView(
    val instruments: List<Instrument>,
    /** Oldest first. */
    val transactions: List<Transaction>,
    val sources: List<TxnSource>,
    val links: List<TxnLink>,
    val cycles: List<CardCycle>,
    /** Transaction id → the merchant or payee name the resolver settled on. */
    val merchantNames: Map<String, String> = emptyMap(),
    /** The currency every total is in ([LedgerSnapshot.homeCurrency]). */
    val homeCurrency: Currency,
    /** Rates for amounts in other currencies; none yet, so those are left out of totals and flagged. */
    val rates: FxRateSource = FxRateSource.NONE,
) {
    /** What the engines read. */
    val snapshot: LedgerSnapshot =
        LedgerSnapshot(instruments, transactions, links, cycles, homeCurrency = homeCurrency, rates = rates)

    /**
     * Merchant id → the name the resolver settled on, for the tools' results ("City Power Board",
     * not the printed handle "citypowerboard@…"). When one merchant's payments carry different
     * names, the most frequent wins, then the first in alphabetical order.
     */
    fun payeeNames(): Map<String, String> = transactions
        .mapNotNull { txn -> txn.merchantId?.let { id -> merchantNames[txn.id]?.let { id to it } } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, names) ->
            names.groupingBy { it }.eachCount().entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .first().key
        }

    private val instrumentsById = instruments.associateBy { it.id }
    private val transactionsById = transactions.associateBy { it.id }
    private val sourcesByTransaction = sources.groupBy { it.transactionId }
    private val transactionByRawRef = sources.associate { it.rawRef to it.transactionId }
    private val cyclesByKey = cycles.associateBy { it.key }

    fun instrument(id: String): Instrument? = instrumentsById[id]

    fun transaction(id: String): Transaction? = transactionsById[id]

    fun sourcesOf(transactionId: String): List<TxnSource> = sourcesByTransaction[transactionId].orEmpty()

    /** Links that start or end at [transactionId]. */
    fun linksOf(transactionId: String): List<TxnLink> =
        links.filter { it.fromId == transactionId || it.toId == transactionId }

    /** The transaction a raw message or statement line became, if it became one. */
    fun transactionForSource(rawRef: String): Transaction? = transactionByRawRef[rawRef]?.let(transactionsById::get)

    /** A card cycle by [com.manikant.valo.domain.ledger.key], the target of a bill-payment link. */
    fun cycle(key: String): CardCycle? = cyclesByKey[key]

    /** Transactions on one instrument, oldest first. */
    fun transactionsOn(instrumentId: String): List<Transaction> =
        transactions.filter { it.instrumentId == instrumentId }

    companion object {
        /** An empty ledger in [homeCurrency]. */
        fun empty(homeCurrency: Currency) =
            LedgerView(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), homeCurrency = homeCurrency)

        /**
         * The placeholder until the stored ledger has been read (the state is restoring). It holds
         * nothing, so its currency is never shown; the restored ledger carries the real one.
         */
        val EMPTY = empty(Currency.USD)
    }
}

package com.manikant.valo.core.data.pipeline

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.database.StoredLedger
import com.manikant.valo.core.model.CardCycle
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnLink
import com.manikant.valo.core.model.TxnSource
import com.manikant.valo.core.model.fx.FxRate
import com.manikant.valo.core.model.fx.FxRateSource
import com.manikant.valo.core.model.fx.LedgerRates
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.ledger.OwnNameQuestion
import com.manikant.valo.domain.ledger.key
import com.manikant.valo.domain.ledger.merchant.MerchantTags
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.tools.AssistantLedger
import kotlinx.datetime.TimeZone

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
    /**
     * Transaction id → the merchant or payee name the resolver settled on. A ledger read back from
     * the database has none until [withStoredNames] fills them in.
     */
    val merchantNames: Map<String, String> = emptyMap(),
    /**
     * Former merchant ids → the id now ([AssistantLedger.Resolved.merchantAliases]): what anything
     * stored against a merchant id reads it through. Empty for a ledger read back from the
     * database until it is rebuilt.
     */
    val merchantAliases: Map<String, String> = emptyMap(),
    /** The currency every total is in ([LedgerSnapshot.homeCurrency]). */
    val homeCurrency: Currency,
    /**
     * The zone days and months are read in ([LedgerSnapshot.zone]): the device's, as it is when
     * the ledger is published ([com.manikant.valo.core.data.time.TimeZoneSource]).
     */
    val zone: TimeZone,
    /**
     * Rates the user's cards billed spends abroad at, worked out from their alerts
     * ([com.manikant.valo.domain.ledger.ReconciledLedger.billedRates]); stored with the ledger.
     */
    val billedRates: List<FxRate> = emptyList(),
    /** Downloaded reference rates, when the user allowed it; none otherwise. */
    val referenceRates: FxRateSource = FxRateSource.NONE,
    /** Rates the user set for a currency and day ("Set a rate"); stored on their own, not with the ledger. */
    val manualRates: List<FxRate> = emptyList(),
    /**
     * People the user paid who may be the user themselves ("Is <name> you?", #294), most money
     * first. Worked out by a rebuild; none for a ledger read back from the database.
     */
    val ownNameQuestions: List<OwnNameQuestion> = emptyList(),
) {
    /**
     * What amounts in other currencies convert with ([LedgerRates]); one with no rate is left out
     * of totals and flagged.
     */
    val rates: FxRateSource = LedgerRates(billedRates, referenceRates, manualRates)

    /** What the engines read. */
    val snapshot: LedgerSnapshot =
        LedgerSnapshot(
            instruments,
            transactions,
            links,
            cycles,
            homeCurrency = homeCurrency,
            rates = rates,
            zone = zone,
        )

    /** What the database keeps of this ledger. */
    fun stored() = StoredLedger(instruments, transactions, sources, links, cycles, billedRates)

    /** Merchant id → the name the resolver settled on, for the tools' results ([AssistantLedger.payeeNames]). */
    fun payeeNames(): Map<String, String> = AssistantLedger.payeeNames(transactions, merchantNames)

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

    /**
     * This ledger with a name for every transaction that has a merchant but no name yet: a ledger
     * read back from the database has none, and a rebuild names what it carries over only when it
     * also rebuilt that merchant ([CarriedLedger]). Without one, the tools knew such a transaction
     * by what it printed, so a merchant total missed the ones stored with only a UPI ID and payees
     * read "Citypowerboard" (#243 QA-03, P-6). A merchant this ledger already names keeps that
     * name; any other is named from what storage kept ([AssistantLedger.storedNames]), with the
     * active [regions]' dictionary and the user's [rules].
     */
    fun withStoredNames(regions: ActiveRegions, rules: List<Rule>): LedgerView {
        val unnamed = transactions.filter { it.merchantId != null && it.id !in merchantNames }
        if (unnamed.isEmpty()) return this
        fun merchant(txn: Transaction): String = txn.merchantId!!.let { merchantAliases[it] ?: it }
        val named = transactions.filter { it.merchantId != null && it.id in merchantNames }
            .associate { merchant(it) to merchantNames.getValue(it.id) }
        val others = unnamed.filter { merchant(it) !in named }.map { it.copy(merchantId = merchant(it)) }
        val stored = if (others.isEmpty()) emptyMap() else AssistantLedger.storedNames(others, regions, rules, zone)
        val names = unnamed.mapNotNull { txn -> (named[merchant(txn)] ?: stored[txn.id])?.let { txn.id to it } }
        return if (names.isEmpty()) this else copy(merchantNames = merchantNames + names)
    }

    /**
     * This ledger with the user's tags ([MerchantTags]) applied, also to transactions no rebuild
     * reproduces (carried or restored), which keep the category they were stored with otherwise.
     */
    fun withTags(rules: List<Rule>): LedgerView {
        val tagged = MerchantTags.apply(transactions, rules, merchantAliases)
        return if (tagged == transactions) this else copy(transactions = tagged)
    }

    /** Transactions on one instrument, oldest first. */
    fun transactionsOn(instrumentId: String): List<Transaction> =
        transactions.filter { it.instrumentId == instrumentId }

    companion object {
        /** An empty ledger in [homeCurrency], its days in [zone]. */
        fun empty(homeCurrency: Currency, zone: TimeZone) = LedgerView(
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            emptyList(),
            homeCurrency = homeCurrency,
            zone = zone,
        )

        /**
         * The placeholder until the stored ledger has been read (the state is restoring). It holds
         * nothing, so its currency and zone are never used; the restored ledger carries the real ones.
         */
        val EMPTY = empty(Currency.USD, TimeZone.UTC)
    }
}

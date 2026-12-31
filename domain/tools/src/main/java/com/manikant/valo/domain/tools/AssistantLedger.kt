package com.manikant.valo.domain.tools

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.model.Goal
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.Merchant
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.Statement
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.domain.engines.BalanceAnchor
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.Payees
import com.manikant.valo.domain.engines.SetAsides
import com.manikant.valo.domain.ledger.ReconciledLedger
import com.manikant.valo.domain.ledger.merchant.BillKinds
import com.manikant.valo.domain.ledger.merchant.Categories
import com.manikant.valo.domain.ledger.merchant.MerchantDictionary
import com.manikant.valo.domain.ledger.merchant.MerchantResolver
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone

/**
 * How the ledger the assistant's tools read is made, in one place for the app (`:core:data`'s
 * pipeline) and the evals (`tools-cli`): whatever the tools see on the phone, the evals see too.
 * Every step is pure; the callers bring their own inputs (live capture, or a persona's fixtures).
 *
 * 1. [resolve] the reconciled ledger's merchants and categories: the active packs' merchant
 *    dictionary, then the user's rules.
 * 2. [payeeNames]: each merchant by the name the resolver settled on, so tools say "City Power
 *    Board", never the printed handle.
 * 3. [owedAnchors]: each card's and BNPL account's balance at its first statement.
 * 4. [toolLedger]: all of it, with today, the number style and the user's own inputs.
 */
object AssistantLedger {

    /** The ledger with merchants and categories filled in, and the name each transaction's payee resolved to. */
    class Resolved(
        val ledger: ReconciledLedger,
        /** Transaction id → the merchant or payee name the resolver settled on. */
        val merchantNames: Map<String, String>,
        /**
         * Merchant ids this ledger's merchants could have been known by → their id now
         * ([MerchantResolver.idAliases]), so an id stored before printings joined two merchants
         * still finds its merchant.
         */
        val merchantAliases: Map<String, String> = emptyMap(),
    ) {
        /** [payeeNames] of this ledger. */
        val payeeNames: Map<String, String> by lazy { payeeNames(ledger.transactions, merchantNames) }
    }

    /**
     * Fills in [reconciled]'s merchants and categories from [regions]' dictionary, then [rules];
     * days of the month (a biller's usual day) are read in [zone].
     */
    fun resolve(reconciled: ReconciledLedger, regions: ActiveRegions, rules: List<Rule>, zone: TimeZone): Resolved {
        val resolver = MerchantResolver(MerchantDictionary.of(regions), rules, zone)
        val resolutions = resolver.resolveAll(reconciled)
        val transactions = reconciled.transactions.map { txn ->
            resolutions[txn.id]?.let { txn.copy(merchantId = it.merchantId, categoryId = it.categoryId) } ?: txn
        }
        val names = resolutions.mapNotNull { (id, resolution) -> resolution.displayName?.let { id to it } }.toMap()
        return Resolved(reconciled.copy(transactions = transactions), names, resolver.idAliases(reconciled))
    }

    /**
     * Transaction id → its merchant's name, for transactions read back from storage without the
     * names [resolve] gave them (a restored ledger, or what a rebuild carries over): from what
     * storage kept, [regions]' dictionary and the user's [rules] ([MerchantResolver.storedNames]).
     * So the tools find and name a merchant the same before a rebuild as after it.
     */
    fun storedNames(
        transactions: List<Transaction>,
        regions: ActiveRegions,
        rules: List<Rule>,
        zone: TimeZone,
    ): Map<String, String> = MerchantResolver(MerchantDictionary.of(regions), rules, zone).storedNames(transactions)

    /**
     * Merchant id → the name the resolver settled on, from [merchantNames] (transaction id → name).
     * The resolver gives every transaction of a merchant the same name, the best way the whole
     * ledger printed it ([MerchantResolver.resolveAll]), so it is the same in every period and
     * screen. Should names still differ (a caller's own map), the most frequent wins, then the first
     * in alphabetical order.
     */
    fun payeeNames(transactions: List<Transaction>, merchantNames: Map<String, String>): Map<String, String> =
        transactions
            .mapNotNull { txn -> txn.merchantId?.let { id -> merchantNames[txn.id]?.let { id to it } } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, names) ->
                names.groupingBy { it }.eachCount().entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .first().key
            }

    /**
     * Each card's and BNPL account's balance owed at the start of its first statement in
     * [statements], leaving out [rejected] ones. A statement names its instrument by id, else by
     * its last 4 digits among [instruments]. Statements hold money held, so the amount owed is the
     * opening balance's negative.
     */
    fun owedAnchors(
        statements: List<Statement>,
        instruments: List<Instrument>,
        rejected: Set<String>,
    ): List<BalanceAnchor> = statements.filter { it.id !in rejected }
        .mapNotNull { statement ->
            instrumentOf(statement, instruments)?.takeIf { it.type in LedgerSnapshot.LIABILITIES }
                ?.let { it to statement }
        }
        .groupBy({ it.first.id }, { it.second })
        .map { (instrumentId, own) ->
            val first = own.minBy { it.periodStart }
            BalanceAnchor(instrumentId, first.periodStart, -first.openingBalance)
        }

    /** The instrument [statement] is for: by id, else by its last 4 digits. */
    fun instrumentOf(statement: Statement, instruments: List<Instrument>): Instrument? =
        statement.instrumentId?.let { id -> instruments.firstOrNull { it.id == id } }
            ?: statement.instrumentLast4?.let { last4 -> instruments.firstOrNull { it.last4 == last4 } }

    /** The tools' ledger for one question. */
    @Suppress("LongParameterList") // The tools read each of these; a holder would only move the list.
    fun toolLedger(
        snapshot: LedgerSnapshot,
        today: LocalDate,
        style: NumberingStyle,
        payeeNames: Map<String, String>,
        balanceAnchors: List<BalanceAnchor> = emptyList(),
        owedAnchors: List<BalanceAnchor> = emptyList(),
        goals: List<Goal> = emptyList(),
        merchantAliases: Map<String, String> = emptyMap(),
        financialYearStart: Month = Month.JANUARY,
        merchantSeeds: List<Merchant> = emptyList(),
        setAsides: SetAsides = SetAsides.NONE,
    ): ToolLedger = ToolLedger(
        snapshot = snapshot,
        today = today,
        style = style,
        balanceAnchors = balanceAnchors,
        owedAnchors = owedAnchors,
        goals = goals,
        names = payeeNames,
        merchantAliases = merchantAliases,
        financialYearStart = financialYearStart,
        billKinds = billKinds(snapshot.transactions, payeeNames, merchantSeeds),
        setAsides = setAsides,
    )

    /**
     * The kind of bill each bill payee sends ([BillKinds]), by merchant id: the kind the region
     * packs' [merchantSeeds] give the biller, else the one its name says ([BillKinds.fromName]).
     * Only payees with a payment in bills and utilities: one the user tagged into a category of
     * their own has left it. Payees of no known kind are left out.
     */
    fun billKinds(
        transactions: List<Transaction>,
        payeeNames: Map<String, String>,
        merchantSeeds: List<Merchant>,
    ): Map<String, String> {
        val known = merchantSeeds.mapNotNull { seed -> seed.billKind?.let { seed.id to it } }.toMap()
        return transactions.asSequence()
            .filter { it.categoryId == Categories.BILLS_UTILITIES }
            .mapNotNull { it.merchantId?.let { id -> id to it } }
            .distinctBy { it.first }
            .mapNotNull { (id, txn) ->
                (known[id] ?: BillKinds.fromName(payeeNames[id] ?: Payees.name(txn) ?: id))?.let { id to it }
            }
            .toMap()
    }
}

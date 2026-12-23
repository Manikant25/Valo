package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.ReconciledLedger
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** Where a transaction's merchant and category came from. */
enum class ResolutionSource {
    /** A rule from the user's corrections (or a label they accepted). */
    RULE,

    /** The seed dictionary. */
    DICTIONARY,

    /** The kind alone settles the category (EMI, fee, interest, ATM), or the kind has none (income, own moves). */
    KIND,

    /** No one knows it yet: a candidate for [MerchantLabeler]. */
    UNKNOWN,
}

/** The merchant and category of one transaction. */
data class MerchantResolution(
    /** A dictionary id, or `k-<key>` for a party only the user's data knows; `null` when the kind has no merchant. */
    val merchantId: String?,
    val displayName: String?,
    val categoryId: String?,
    val source: ResolutionSource,
    /** The user rule that matched, if one did. */
    val ruleId: String? = null,
    /** A kind the matching rule corrects the transaction to. */
    val ruleKind: TxnKind? = null,
    /** Looks like a person paid by UPI or transfer, not a business. */
    val isPerson: Boolean = false,
)

/**
 * Names the merchant or payee of each transaction and gives it a category:
 * 1. the kind first: EMIs, fees, interest charges and ATM withdrawals have a fixed category, and
 *    income and moves between own instruments have none ([Categories]);
 * 2. then the user's [Rule]s (their corrections, newest first), which beat the dictionary;
 * 3. then the seed [MerchantDictionary];
 * 4. what's left is unknown and goes to the [MerchantLabeler] through [labelRequests].
 *
 * Every printing of a transaction (an SMS's descriptor, a notification's name, the statement's
 * UPI ID) is cleaned ([MerchantAliases]) and tried. In [categorize], printings that appear
 * together on one transaction, or where one is a truncation of another, are one merchant, so a
 * merchant nobody knows still gets one id across all its printings.
 */
class MerchantResolver(
    /** The active region packs' seeds ([MerchantDictionary.of]); its aliases clean every printing. */
    private val dictionary: MerchantDictionary = MerchantDictionary.EMPTY,
    rules: List<Rule> = emptyList(),
    private val zone: TimeZone = TimeZone.of("Asia/Kolkata"),
) {
    private val aliases = dictionary.aliases
    private val regionWords = dictionary.aliases.businessWords
    private val dictionaryIds = dictionary.merchants.map { it.id }.toSet()

    private val rules: List<CompiledRule> = rules.reversed().mapNotNull { rule ->
        aliases.clean(rule.matcher)?.let { CompiledRule(rule, it) }
    }

    /** A resolver that also knows [rule], which wins over every older one. */
    fun withRule(rule: Rule): MerchantResolver =
        MerchantResolver(dictionary, this.rules.reversed().map { it.rule } + rule, zone)

    /** The merchant and category of a transaction of [kind] whose sources printed [printed]. */
    fun resolve(printed: List<String>, kind: TxnKind, direction: Direction): MerchantResolution =
        resolveNames(printed.mapNotNull(aliases::clean), kind, direction, clusterOf = null)

    /** [ledger] with every transaction's merchant and category filled in. */
    fun categorize(ledger: ReconciledLedger): ReconciledLedger {
        val resolutions = resolveAll(ledger)
        return ledger.copy(
            transactions = ledger.transactions.map { txn ->
                val resolution = resolutions.getValue(txn.id)
                txn.copy(merchantId = resolution.merchantId, categoryId = resolution.categoryId)
            },
        )
    }

    /**
     * Each transaction's resolution, by id. Every transaction of one merchant gets the same
     * [MerchantResolution.displayName]: the dictionary's name, else the best way the whole ledger
     * printed it ([MerchantNames]), so a merchant is called the same in every period and screen.
     */
    fun resolveAll(ledger: ReconciledLedger): Map<String, MerchantResolution> {
        val names = ledger.transactions.associate { txn -> txn.id to printedNames(ledger, txn) }
        val clusters = Clusters(ledger.transactions.filter { hasMerchant(it.kind) }.map { names.getValue(it.id) })
        val resolutions = ledger.transactions.associate { txn ->
            txn.id to resolveNames(names.getValue(txn.id), txn.kind, txn.direction, clusters::canonical)
        }
        val shown = shownNames(resolutions, names)
        return resolutions.mapValues { (_, resolution) ->
            shown[resolution.merchantId]?.let { resolution.copy(displayName = it) } ?: resolution
        }
    }

    /**
     * Merchant id → its one name, for merchants the dictionary doesn't name: the best of every
     * printing of its transactions and the user's rule that matched them ([MerchantNames]).
     */
    private fun shownNames(
        resolutions: Map<String, MerchantResolution>,
        printed: Map<String, List<PrintedName>>,
    ): Map<String, String> {
        val rulesById = rules.reversed().associateBy { it.rule.id } // The newest rule of an id wins.
        return resolutions.entries
            .filter { (_, resolution) -> resolution.merchantId != null && resolution.merchantId !in dictionaryIds }
            .groupBy({ it.value.merchantId!! }) { (txnId, resolution) ->
                printed.getValue(txnId) + listOfNotNull(resolution.ruleId?.let(rulesById::get)?.name)
            }
            .mapNotNull { (merchantId, printings) ->
                MerchantNames.best(printings.flatten())?.let {
                    merchantId to
                        it.display
                }
            }
            .toMap()
    }

    /**
     * Spending with merchants and payees nobody knows, one request per merchant, largest total
     * first: what the LLM is asked to label.
     */
    fun labelRequests(ledger: ReconciledLedger): List<LabelRequest> {
        val resolutions = resolveAll(ledger)
        val unknown = ledger.transactions.filter { txn ->
            txn.direction == Direction.DEBIT && txn.kind in LABELLED_KINDS &&
                resolutions.getValue(txn.id).source == ResolutionSource.UNKNOWN
        }
        return unknown.groupBy { resolutions.getValue(it.id).merchantId!! }.map { (merchantId, txns) ->
            val first = resolutions.getValue(txns.first().id)
            LabelRequest(
                merchantId = merchantId,
                displayName = first.displayName ?: merchantId,
                printed = txns.flatMap { ledger.printedCounterparties[it.id].orEmpty() }.distinct().sorted(),
                isPerson = txns.any { resolutions.getValue(it.id).isPerson },
                count = txns.size,
                total = txns.map { it.amount }.reduce(Money::plus),
                daysOfMonth = txns.sortedBy { it.occurredAt }.map { it.occurredAt.toLocalDateTime(zone).date.day },
            )
        }.sortedWith(compareByDescending<LabelRequest> { it.total }.thenBy { it.merchantId })
    }

    private fun resolveNames(
        names: List<PrintedName>,
        kind: TxnKind,
        direction: Direction,
        clusterOf: ((String) -> String)?,
    ): MerchantResolution {
        val fixed = Categories.forKind(kind, direction)
        if (!hasMerchant(kind)) return MerchantResolution(null, null, fixed, ResolutionSource.KIND)
        val noCategory = Categories.uncategorized(kind, direction)
        val rule = names.firstNotNullOfOrNull { name -> rules.firstOrNull { it.matches(name.key) } }
        val known = names.sortedBy { it.isVpa }.firstNotNullOfOrNull(dictionary::lookup)
        val source = sourceOf(rule, known != null, kindDecides = fixed != null || noCategory)
        val matched = rule?.rule?.categoryId ?: known?.categoryId
        return MerchantResolution(
            merchantId = known?.id ?: rule?.let { "k-${it.key}" } ?: unknownId(names, clusterOf),
            displayName = known?.displayName ?: shownName(names)?.display,
            categoryId = if (noCategory) null else fixed ?: matched,
            source = source,
            ruleId = rule?.rule?.id,
            ruleKind = rule?.rule?.kind,
            isPerson = source == ResolutionSource.UNKNOWN && PersonNames.looksLikePerson(names, regionWords),
        )
    }

    private fun sourceOf(rule: CompiledRule?, known: Boolean, kindDecides: Boolean): ResolutionSource = when {
        rule != null -> ResolutionSource.RULE
        known -> ResolutionSource.DICTIONARY
        kindDecides -> ResolutionSource.KIND
        else -> ResolutionSource.UNKNOWN
    }

    /** A written name reads better than a UPI ID. */
    private fun shownName(names: List<PrintedName>): PrintedName? =
        names.firstOrNull { !it.isVpa } ?: names.firstOrNull()

    /** `k-<key>` of the merchant's cluster, so every printing of an unknown merchant shares one id. */
    private fun unknownId(names: List<PrintedName>, clusterOf: ((String) -> String)?): String? =
        shownName(names)?.key?.let { key -> "k-" + (clusterOf?.invoke(key) ?: key) }

    private fun printedNames(ledger: ReconciledLedger, txn: Transaction): List<PrintedName> =
        (ledger.printedCounterparties[txn.id] ?: listOfNotNull(txn.counterparty)).mapNotNull(aliases::clean)

    private class CompiledRule(val rule: Rule, val name: PrintedName) {
        val key: String = name.key

        /**
         * The same key, or one a truncation of the other: a rule for "Udupi Tiffin House" matches
         * `UDUPITIFFINHOU*JPR`.
         */
        fun matches(other: String): Boolean {
            val (short, long) = if (key.length <= other.length) key to other else other to key
            return short == long || (short.length >= MIN_RULE_PREFIX && long.startsWith(short))
        }
    }

    /**
     * Printings that are one merchant: those on the same transaction, and those where one key is
     * a truncation of exactly one other merchant's key. Each group is named by its longest name.
     */
    private class Clusters(transactions: Collection<List<PrintedName>>) {
        private val parent = HashMap<String, String>()
        private val isName = HashSet<String>()

        init {
            transactions.forEach { names ->
                names.forEach { parent.putIfAbsent(it.key, it.key) }
                names.filter { !it.isVpa }.forEach { isName += it.key }
                names.zipWithNext().forEach { (a, b) -> union(a.key, b.key) }
            }
            val keys = parent.keys.sortedWith(compareBy<String> { it.length }.thenBy { it })
            keys.filter { it.length >= MIN_RULE_PREFIX }.forEach { short ->
                val longer = keys.filter { it.length > short.length && it.startsWith(short) }.map(::find).toSet()
                longer.singleOrNull()?.let { union(short, it) }
            }
        }

        private val canonicalOf: Map<String, String> = parent.keys.groupBy(::find).values.flatMap { members ->
            val best = members.sortedWith(
                compareBy<String> { it !in isName }.thenByDescending { it.length }.thenBy { it },
            ).first()
            members.map { it to best }
        }.toMap()

        fun canonical(key: String): String = canonicalOf[key] ?: key

        private fun find(key: String): String {
            var root = key
            while (parent.getValue(root) != root) root = parent.getValue(root)
            return root
        }

        private fun union(a: String, b: String) {
            val (x, y) = listOf(find(a), find(b)).sorted()
            if (x != y) parent[y] = x
        }
    }

    companion object {
        /** A rule's key and a printing at least this long match when one starts the other. */
        const val MIN_RULE_PREFIX = 5

        /** Bank-generated charges and own moves have no merchant. */
        private val NO_MERCHANT = setOf(
            TxnKind.ATM_WITHDRAWAL,
            TxnKind.FEE,
            TxnKind.INTEREST,
            TxnKind.INTERNAL_TRANSFER,
            TxnKind.CARD_BILL_PAYMENT,
            TxnKind.TOPUP,
        )

        private val LABELLED_KINDS = setOf(TxnKind.PURCHASE, TxnKind.EMI)

        private fun hasMerchant(kind: TxnKind) = kind !in NO_MERCHANT

        /**
         * The rule a user's correction creates: transactions printed like [printed] get
         * [categoryId] (and [kind], when they corrected that too).
         */
        fun ruleFromCorrection(
            id: String,
            printed: String,
            categoryId: String?,
            kind: TxnKind? = null,
            aliases: MerchantAliases = MerchantAliases(),
        ): Rule {
            require(categoryId == null || categoryId in Categories.ALL) { "unknown category $categoryId" }
            val name = requireNotNull(aliases.clean(printed)) { "nothing to match in \"$printed\"" }
            return Rule(id = id, matcher = name.display, categoryId = categoryId, kind = kind)
        }
    }
}

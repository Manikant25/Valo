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
    /**
     * A dictionary id, or `k-<key>` for a party only the user's data knows ([MerchantResolver.resolveAll]
     * says which key); `null` when the kind has no merchant.
     */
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
 * together on one transaction, that one user rule matches, or where one is a truncation of
 * another, are one merchant, so a merchant nobody knows still gets one id across all its printings.
 *
 * **Ids are stable** (#148): a merchant's id is `k-` + the key of the first printing the ledger
 * saw of it (its earliest transaction's first source), not of its best printing, so a better
 * printing arriving later renames the merchant ([MerchantNames]) but keeps its id, and so does a
 * user's rule. When later printings join two merchants into one, the one seen first keeps its id
 * and [idAliases] maps the other's (and every id one of its printings would have had) to it.
 */
@Suppress("TooManyFunctions") // Resolving, naming and aliasing one ledger's merchants share the compiled rules.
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

    /**
     * The merchant and category of a transaction of [kind] whose sources printed [printed], on its
     * own: its id is its first printing's, as if it were the merchant's first transaction.
     */
    fun resolve(printed: List<String>, kind: TxnKind, direction: Direction): MerchantResolution =
        resolveNames(printed.mapNotNull(aliases::clean), kind, direction, idOf = null)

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
        val clusters = Clusters.of(ledger, names, rules)
        val resolutions = ledger.transactions.associate { txn ->
            txn.id to resolveNames(names.getValue(txn.id), txn.kind, txn.direction, clusters::idOf)
        }
        val shown = shownNames(resolutions, names)
        return resolutions.mapValues { (_, resolution) ->
            shown[resolution.merchantId]?.let { resolution.copy(displayName = it) } ?: resolution
        }
    }

    /**
     * Each transaction's merchant name, by transaction id, for transactions read back from storage
     * (a restored ledger, or what a rebuild carries over): they keep their merchant id but only one
     * printing each, the counterparty, where [resolveAll] saw every source's. Without this, a
     * transaction stored with only its UPI ID (the bank's SMS) was known by that ID: a filter on the
     * merchant's name missed it, and its payee read "Udupitiffin" (#243 QA-03, P-6).
     *
     * A merchant gets the dictionary's name, else the best ([MerchantNames]) of all its
     * transactions' stored printings and the user's rules that match them, so one written printing
     * anywhere names all of them. Transactions with no merchant id or no printing get none.
     */
    fun storedNames(transactions: List<Transaction>): Map<String, String> {
        val known = dictionary.merchants.associate { it.id to it.displayName }

        /** The best of [txns]' stored printings and the names of the user's rules that match them. */
        fun storedName(txns: List<Transaction>): String? {
            val printed = txns.mapNotNull { txn -> txn.counterparty?.let(aliases::clean) }
            val named = printed.mapNotNull { name -> rules.firstOrNull { it.matches(name.key) }?.name }
            return MerchantNames.best(printed + named)?.display
        }
        val byMerchant = transactions.filter { it.merchantId != null }.groupBy { it.merchantId!! }
            .mapNotNull { (merchantId, txns) -> (known[merchantId] ?: storedName(txns))?.let { merchantId to it } }
            .toMap()
        return transactions.mapNotNull { txn -> txn.merchantId?.let(byMerchant::get)?.let { txn.id to it } }.toMap()
    }

    /**
     * Every merchant id [ledger]'s merchants could have been known by that isn't their id now →
     * the id now: `k-<key>` of each of a merchant's printings, and of the user rules that match it.
     * Anything stored against an id (an alert, a filter, a rename) reads it through this, so it
     * keeps pointing at its merchant after printings join two merchants into one. It needs nothing
     * stored: the ledger is rebuilt from all its inputs, so every printing an id was ever made from
     * is still in it.
     */
    fun idAliases(ledger: ReconciledLedger): Map<String, String> {
        val names = ledger.transactions.associate { txn -> txn.id to printedNames(ledger, txn) }
        return Clusters.of(ledger, names, rules).aliases()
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
        idOf: ((String) -> String)?,
    ): MerchantResolution {
        val fixed = Categories.forKind(kind, direction)
        if (!hasMerchant(kind)) return MerchantResolution(null, null, fixed, ResolutionSource.KIND)
        val noCategory = Categories.uncategorized(kind, direction)
        val rule = names.firstNotNullOfOrNull { name -> rules.firstOrNull { it.matches(name.key) } }
        val known = names.sortedBy { it.isVpa }.firstNotNullOfOrNull(dictionary::lookup)
        val source = sourceOf(rule, known != null, kindDecides = fixed != null || noCategory)
        val matched = rule?.rule?.categoryId ?: known?.categoryId
        return MerchantResolution(
            merchantId = known?.id ?: names.firstOrNull()?.let { "k-" + (idOf?.invoke(it.key) ?: it.key) },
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
     * Printings that are one merchant: those on the same transaction, those the same user rule
     * matches (the newest rule matching a key, as [resolveNames] picks it), and a key that is a
     * truncation of exactly one other merchant's keys. Truncations are tried longest first, so a
     * short key (`mobitel`, a UPI ID's local part) whose longer keys (`mobitelrecharg`,
     * `mobitelrecharge`) are already one merchant joins it; one that starts two merchants' keys
     * joins neither, since a wrong merge would mix two merchants' spending.
     *
     * Each merchant's id key is the first printing of its oldest transaction ([transactions] come
     * oldest first), so it stays as printings are added.
     */
    private class Clusters(transactions: List<List<PrintedName>>, rules: List<CompiledRule>) {
        private val parent = HashMap<String, String>()

        init {
            transactions.forEach { names ->
                names.forEach { parent.putIfAbsent(it.key, it.key) }
                names.zipWithNext().forEach { (a, b) -> union(a.key, b.key) }
            }
            val keys = parent.keys.sorted()
            keys.groupBy { key -> rules.firstOrNull { it.matches(key) } }
                .forEach { (rule, matched) ->
                    if (rule !=
                        null
                    ) {
                        matched.zipWithNext().forEach { (a, b) -> union(a, b) }
                    }
                }
            val byLength = keys.sortedWith(compareByDescending<String> { it.length }.thenBy { it })
            byLength.filter { it.length >= MIN_RULE_PREFIX }.forEach { short ->
                val longer = keys.filter { it.length > short.length && it.startsWith(short) }.map(::find).toSet()
                longer.singleOrNull()?.let { union(short, it) }
            }
        }

        /** Each group's root → the key its id is made from. */
        private val idKeys: Map<String, String> = buildMap {
            transactions.forEach { names -> names.firstOrNull()?.let { putIfAbsent(find(it.key), it.key) } }
        }

        /**
         * Each user rule's key → the root of the merchant it is used for, kept for [aliases]: before
         * #148 a rule gave its merchant the id `k-<rule key>`.
         */
        private val ruleKeys: Map<String, String> = rules.mapNotNull { rule ->
            keys().firstOrNull { key -> rules.firstOrNull { it.matches(key) } === rule }?.let { rule.key to find(it) }
        }.toMap()

        /** The key of the id of the merchant [key] was printed for. */
        fun idOf(key: String): String = parent[key]?.let { idKeys[find(key)] } ?: key

        fun aliases(): Map<String, String> {
            val printed = parent.keys.associate { "k-$it" to "k-" + idOf(it) }
            val fromRules = ruleKeys.mapNotNull { (ruleKey, root) ->
                idKeys[root]?.let { "k-$ruleKey" to "k-$it" }
            }.filter { (old, _) -> old !in printed }
            return (printed + fromRules).filter { (old, now) -> old != now }
        }

        private fun keys(): List<String> = parent.keys.sorted()

        companion object {
            /** The merchants of [ledger]'s transactions that have one, from their [names], oldest first. */
            fun of(ledger: ReconciledLedger, names: Map<String, List<PrintedName>>, rules: List<CompiledRule>) =
                Clusters(
                    ledger.transactions.filter { hasMerchant(it.kind) }
                        .sortedWith(compareBy({ it.occurredAt }, { it.id }))
                        .map { names.getValue(it.id) },
                    rules,
                )
        }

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
            require(categoryId == null || Categories.isValid(categoryId)) { "unknown category $categoryId" }
            val name = requireNotNull(aliases.clean(printed)) { "nothing to match in \"$printed\"" }
            return Rule(id = id, matcher = name.display, categoryId = categoryId, kind = kind)
        }
    }
}

package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.Transaction

/**
 * A payee the user tagged ("Gym", "Vegetable seller", or a v1 category): every payment to it, past
 * and future, gets that category. A tag is a user [Rule], so the resolver applies it by name to
 * what the ledger is rebuilt from, and its id names the merchant (`tag-<merchant id>`), so [apply]
 * also reaches transactions no rebuild reproduces: those a stored ledger carries, or all of a
 * ledger restored after a restart, which keep the category they were stored with.
 */
object MerchantTags {

    private const val PREFIX = "tag-"

    /** Payees without a merchant id are keyed by their printed counterparty (a UPI id or a name). */
    private const val COUNTERPARTY = "cp:"

    /**
     * The rule that tags [txn]'s payee with [categoryId]: [printed] is its name as the resolver
     * settled on it, else its counterparty. `null` when the transaction has no payee to tag, or
     * its kind fixes its category (an EMI, a fee) or gives it none (income, a transfer).
     */
    fun rule(txn: Transaction, printed: String?, categoryId: String): Rule? {
        require(Categories.isValid(categoryId)) { "unknown category $categoryId" }
        val key = keyOf(txn)?.takeIf { taggable(txn) }
        val matcher = printed?.takeIf { it.isNotBlank() } ?: txn.counterparty?.takeIf { it.isNotBlank() }
        return if (key == null || matcher == null) null else Rule(PREFIX + key, matcher, categoryId, kind = null)
    }

    /**
     * The rule that takes [txn]'s payee's tag away: the same id with no category. A rebuild gives
     * the payee's payments what the resolver finds again; [apply] takes a user's own category off
     * those it can't rebuild (carried or restored), which then have none until tagged again.
     */
    fun untagRule(txn: Transaction, printed: String?): Rule? =
        rule(txn, printed, Categories.OTHER)?.copy(categoryId = null)

    /** Whether the user can tag [txn]: a payment whose category comes from who it went to. */
    fun taggable(txn: Transaction): Boolean =
        !Categories.uncategorized(txn.kind, txn.direction) && Categories.forKind(txn.kind, txn.direction) == null &&
            keyOf(txn) != null

    /**
     * [transactions] with the tags in [rules] applied: each tagged payee's payments get its
     * category. [aliases] maps former merchant ids to the id now, so a tag follows its merchant
     * when printings join two merchants into one. The newest tag of a payee wins.
     */
    fun apply(
        transactions: List<Transaction>,
        rules: List<Rule>,
        aliases: Map<String, String> = emptyMap(),
    ): List<Transaction> {
        // A tag rule with no category is a tag the user took away (untagRule).
        val tags: Map<String, String?> = rules.asSequence()
            .filter { it.id.startsWith(PREFIX) }
            .associate { rule -> current(rule.id.removePrefix(PREFIX), aliases) to rule.categoryId }
        if (tags.isEmpty()) return transactions
        return transactions.map { txn ->
            val key = keyOf(txn)?.let { current(it, aliases) }
            when {
                key == null || key !in tags || !taggable(txn) -> txn
                else -> tagged(txn, tags[key])
            }
        }
    }

    private fun tagged(txn: Transaction, tag: String?): Transaction = when {
        tag != null -> if (tag == txn.categoryId) txn else txn.copy(categoryId = tag)
        txn.categoryId?.let(Categories::isUser) == true -> txn.copy(categoryId = null)
        else -> txn
    }

    private fun keyOf(txn: Transaction): String? =
        txn.merchantId ?: txn.counterparty?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { COUNTERPARTY + it }

    private fun current(key: String, aliases: Map<String, String>): String = aliases[key] ?: key
}

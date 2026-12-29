package com.manikant.valo.domain.tools

import com.manikant.valo.domain.engines.Payees

/**
 * The names a ledger's payments can be found by, worked out once per ledger (#282). Resolving a
 * question's terms asks "did the user pay anyone called …?" for many runs of its words; each ask
 * used to normalise every name of every transaction again, which on a phone took a large part of
 * a question's context time. The answers are the same as [ToolScope]'s merchant filter gives.
 *
 * [of] keeps the index of the last ledger it was asked for, so the chat builds it when the ledger
 * changes and every question after finds it ready.
 */
internal class MerchantIndex private constructor(private val ledger: ToolLedger) {

    /** Each payment's names, normalised, and the name the user knows it by: one entry per set, in ledger order. */
    private val payees: List<Payee> = ledger.snapshot.transactions
        .map { txn ->
            val known = txn.merchantId?.let(ledger.names::get) ?: Payees.name(txn)
            val ids = listOfNotNull(txn.merchantId, txn.merchantId?.let(ledger.names::get), Payees.name(txn))
                .map(::normalize)
            val named = listOfNotNull(txn.merchantId, known, Payees.name(txn)).map(::normalize)
            Payee(ids, named, known)
        }
        .distinct()

    /** Every normalised name a merchant filter matches against. */
    private val names: List<String> = payees.flatMap { it.ids }.distinct()

    /** Whether any payment is at [name], as a merchant filter would match it ([ToolScope.matches]). */
    fun anyAt(name: String): Boolean {
        val wanted = normalize(ledger.merchantAliases[name] ?: name)
        return wanted.isNotEmpty() && names.any { it == wanted || it.startsWith(wanted) }
    }

    /** As [ToolScope.merchantNamed]: the name the user knows the first matching payment's merchant by. */
    fun merchantNamed(text: String, exact: Boolean): String? {
        val wanted = normalize(ledger.merchantAliases[text] ?: text)
        if (wanted.isEmpty()) return null
        return payees.firstNotNullOfOrNull { payee ->
            payee.known.takeIf { payee.named.any { it == wanted || (!exact && it.startsWith(wanted)) } }
        }
    }

    private fun isFor(other: ToolLedger): Boolean = ledger.snapshot === other.snapshot &&
        ledger.names == other.names && ledger.merchantAliases == other.merchantAliases

    private data class Payee(val ids: List<String>, val named: List<String>, val known: String?)

    companion object {
        @Volatile
        private var last: MerchantIndex? = null

        /**
         * The index for [ledger]: the last one made when it was for the same payments and names (the
         * ledger snapshot is compared by identity: the pipeline makes a new one on every change).
         */
        fun of(ledger: ToolLedger): MerchantIndex {
            val current = last
            return if (current != null && current.isFor(ledger)) current else MerchantIndex(ledger).also { last = it }
        }

        private fun normalize(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }
    }
}

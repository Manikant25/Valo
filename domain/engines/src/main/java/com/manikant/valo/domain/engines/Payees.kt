package com.manikant.valo.domain.engines

import com.manikant.valo.core.model.Transaction

/**
 * Who a payment went to, as the engines group it: the merchant id the ledger resolved, else the
 * printed payee reduced to lowercase letters and digits ("STREAMLY*JPR" and "streamly" differ, so
 * the merchant id is preferred). `null` when neither is known.
 */
internal object Payees {

    fun key(txn: Transaction): String? = txn.merchantId
        ?: txn.counterparty?.lowercase()?.filter { it.isLetterOrDigit() }?.ifEmpty { null }

    /**
     * A readable name for [txn]'s payee, from what was printed: the part before a `*` or `@`
     * (`STREAMLY*JPR`, `netnova@kestrel`), with dots, underscores and dashes read as spaces, and
     * title-cased when it was all one case. Falls back to the merchant id without its `k-` prefix.
     */
    fun name(txn: Transaction): String? = display(txn.counterparty) ?: txn.merchantId?.removePrefix(LOCAL_ID)

    fun display(printed: String?): String? {
        val head = printed?.substringBefore('*')?.substringBefore('@')?.replace(SEPARATORS, " ")?.trim()
        if (head.isNullOrEmpty()) return null
        val oneCase = head == head.uppercase() || head == head.lowercase()
        return if (!oneCase) {
            head
        } else {
            head.lowercase().split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.uppercaseChar() } }
        }
    }

    private const val LOCAL_ID = "k-"
    private val SEPARATORS = Regex("[\\s._-]+")
}

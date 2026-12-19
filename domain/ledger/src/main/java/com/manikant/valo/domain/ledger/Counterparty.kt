package com.manikant.valo.domain.ledger

/**
 * Comparison keys for merchant and payee text as banks print it: a UPI ID (`quickbasket@amber`),
 * a card descriptor (`QUICKBASKET*BLR`) or a name (`QuickBasket`, `QUICKBASKET`). Only for
 * matching refunds, reversals and own payees; naming merchants is the merchant resolver's job.
 */
internal object Counterparty {

    /** Tokens that payment apps add to a handle's local part without naming the payee (the packs add their rails'). */
    private val VPA_NOISE = setOf("pay", "payment", "payments", "ok", "rzp", "merchant")

    /** Shorter keys match too much: a refund from "ABC" must not attach to a purchase at "ABCD MART". */
    private const val MIN_PREFIX = 5

    fun isVpa(text: String): Boolean = '@' in text && text.none { it.isWhitespace() }

    /** `(local part, handle)` of a UPI ID, lower case. */
    fun vpaParts(text: String): Pair<String, String>? {
        if (!isVpa(text)) return null
        val at = text.lastIndexOf('@')
        return text.substring(0, at).lowercase() to text.substring(at + 1).lowercase()
    }

    /** Lower-case letters and digits only: `"Arjun  Mehta"` and `"ARJUN MEHTA"` agree. */
    fun compact(text: String): String = text.lowercase().filter { it.isLetterOrDigit() }

    /**
     * A key that the different printings of one merchant share: the UPI ID's local part without
     * app noise and trailing digits, or the name before a descriptor's `*CITY`, compacted.
     */
    fun key(text: String, handleNoise: Set<String>): String {
        val vpa = vpaParts(text)
        if (vpa != null) {
            return vpa.first.split('.', '-', '_')
                .map { token -> token.trimEnd { it.isDigit() } }
                .filter { it.isNotEmpty() && it !in VPA_NOISE && it !in handleNoise }
                .joinToString("")
        }
        return compact(text.substringBefore('*'))
    }

    /** Whether two printings plausibly name the same party; descriptors are often truncated. */
    fun sameParty(a: String, b: String, handleNoise: Set<String>): Boolean {
        val x = key(a, handleNoise)
        val y = key(b, handleNoise)
        val (short, long) = if (x.length <= y.length) x to y else y to x
        return short.isNotEmpty() && (short == long || (short.length >= MIN_PREFIX && long.startsWith(short)))
    }
}

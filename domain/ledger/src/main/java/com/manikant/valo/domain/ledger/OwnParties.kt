package com.manikant.valo.domain.ledger

/**
 * Payees and payers that are really the user: their own name as banks print it on transfers, and
 * payee text (a UPI ID, a card's biller ID) that pays into one of their instruments. Seeded from
 * the profile and learned from matched transfer pairs, so a later transfer whose other side never
 * arrives is still recognised.
 */
class OwnParties(ownerNames: Collection<String> = emptyList()) {

    private val names = sortedSetOf<String>()
    private val payees = sortedMapOf<String, String>()

    init {
        ownerNames.forEach(::addOwnerName)
    }

    /** Compacted names; see [isOwner]. */
    val ownerNames: Set<String> get() = names.toSet()

    /** Payee key → the instrument id it pays into. */
    val knownPayees: Map<String, String> get() = payees.toMap()

    fun addOwnerName(name: String) {
        val key = Counterparty.compact(name)
        if (key.isNotEmpty()) names += key
    }

    /** Whether [text] is the user's own name, in any case or spacing. */
    fun isOwner(text: String): Boolean = !Counterparty.isVpa(text) && Counterparty.compact(text) in names

    /** Remember that paying [payee] moves money into [instrumentId]. The first instrument learned wins. */
    fun recordPayee(payee: String, instrumentId: String) {
        val key = payeeKey(payee)
        if (key.isNotEmpty()) payees.putIfAbsent(key, instrumentId)
    }

    /** The own instrument that paying [payee] moves money into, if known. */
    fun instrumentFor(payee: String): String? = payees[payeeKey(payee)]

    private fun payeeKey(text: String): String =
        if (Counterparty.isVpa(text)) text.lowercase() else Counterparty.compact(text)
}

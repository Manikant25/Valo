package com.manikant.valo.domain.ledger

/**
 * Payees and payers that are really the user: their own name as banks print it on transfers, and
 * payee text (a UPI ID, a card's biller ID) that pays into one of their instruments. Seeded from
 * the profile and learned from matched transfer pairs, so a later transfer whose other side never
 * arrives is still recognised.
 *
 * Banks print one name many ways, so [isOwner] accepts the printed variants of a known full name
 * ([OwnerName]): any case, spacing or order, a title in front ("MR", or a pack's [titles]),
 * initials for some parts and a cut-off end. A name of one word (the profile often has only the
 * first name) is never enough on its own: see [sharesFirstName].
 */
@Suppress("TooManyFunctions") // One small question or fact per way a payee can be the user.
class OwnParties(
    /** The user's names from the profile; one of a single word only counts as a first name. */
    ownerNames: Collection<String> = emptyList(),
    /** Titles the active packs' banks print before names; see [OwnerName]. */
    titles: Set<String> = emptySet(),
) {

    private val titles: Set<String> = GENERIC_TITLES + titles.map(Counterparty::compact)
    private val names = sortedMapOf<String, OwnerName>()
    private val payees = sortedMapOf<String, String>()
    private val handles = sortedSetOf<String>()

    /** One-word names the profile gave ("Arjun"): only ever a first name, never a match alone. */
    private val firstNamesOnly = sortedSetOf<String>()

    /** Person keys and UPI IDs the user said are not them ([refuse]): never learned, never matched. */
    private val refused = sortedSetOf<String>()

    init {
        ownerNames.forEach { name ->
            val owner = OwnerName.of(name, this.titles) ?: return@forEach
            if (owner.parts.size > 1) addOwnerName(name) else owner.first?.let(firstNamesOnly::add)
        }
    }

    /** Compacted names, titles left out; see [isOwner]. */
    val ownerNames: Set<String> get() = names.keys.toSet()

    /** Payee key → the instrument id it pays into. */
    val knownPayees: Map<String, String> get() = payees.toMap()

    fun addOwnerName(name: String) {
        val owner = OwnerName.of(name, titles) ?: return
        if (!isRefused(name)) names.putIfAbsent(owner.key, owner)
    }

    /**
     * Whether Valo knows a name the bank prints for the user: a full name from the profile, one a
     * transfer taught, or a payee they confirmed. A one-word profile name doesn't count: it may be
     * a nickname no bank prints.
     */
    val knowsOwner: Boolean get() = names.isNotEmpty()

    /**
     * The user said [payee] (a name or a UPI ID, as printed) is themselves: from now on it is,
     * even a one-word name.
     */
    fun confirm(payee: String) {
        if (Counterparty.isVpa(payee)) recordOwnHandle(payee) else addOwnerName(payee)
    }

    /**
     * The user said [payee] is not themselves: it never matches, and nothing learns it, whatever
     * it shares with their name. Call before anything is learned or confirmed.
     */
    fun refuse(payee: String) {
        (if (Counterparty.isVpa(payee)) payee.lowercase() else personKey(payee))?.let(refused::add)
    }

    /** Whether the user said [text] is not them ([refuse]). */
    fun isRefused(text: String): Boolean =
        (if (Counterparty.isVpa(text)) text.lowercase() else personKey(text)) in refused

    /**
     * Whether [text] is the user's own name: a known name in any case, spacing or order, with or
     * without a title, with initials for some of its parts or its end cut off. A UPI ID never is
     * (see [isOwnHandle]).
     */
    fun isOwner(text: String): Boolean {
        val printed = printedName(text)?.takeUnless { isRefused(text) } ?: return false
        return printed.key in names || names.values.any { it.isPrintedAs(printed) }
    }

    /** Whether [text] is the user: their name ([isOwner]) or a UPI ID of theirs ([isOwnHandle]). */
    fun isSelf(text: String): Boolean = isOwner(text) || isOwnHandle(text)

    /**
     * Whether [text] is a person's name of two or more words, one of which is a known name's
     * first word (the profile's "Arjun" and "ARJUN K MEHTA"). Not proof on its own: a friend can
     * share the first name. [KindClassifier] takes it as the user only when that name also sent
     * the user money.
     */
    fun sharesFirstName(text: String): Boolean {
        val printed = printedName(text)?.takeUnless { isRefused(text) } ?: return false
        val firsts = names.values.mapNotNullTo(HashSet(firstNamesOnly)) { it.first }
        return printed.parts.size >= 2 && printed.parts.any { it in firsts }
    }

    /** The key two printings of one person's name share, whatever their order or title; `null` for a UPI ID. */
    fun personKey(text: String): String? = printedName(text)?.parts?.sorted()?.joinToString(" ")

    /** Remember that paying [payee] moves money into [instrumentId]. The first instrument learned wins. */
    fun recordPayee(payee: String, instrumentId: String) {
        val key = payeeKey(payee)
        if (key.isNotEmpty()) payees.putIfAbsent(key, instrumentId)
    }

    /** The own instrument that paying [payee] moves money into, if known. */
    fun instrumentFor(payee: String): String? = payees[payeeKey(payee)]

    /**
     * Remember that [vpa] is the user's own UPI ID at a bank Valo doesn't read: a payment printed
     * with it and the user's name. Later payments that print only the ID are transfers too.
     */
    fun recordOwnHandle(vpa: String) {
        if (Counterparty.isVpa(vpa) && !isRefused(vpa)) handles += vpa.lowercase()
    }

    /** Whether [text] is a UPI ID [recordOwnHandle] learned. */
    fun isOwnHandle(text: String): Boolean = Counterparty.isVpa(text) && text.lowercase() in handles

    /** [text] as a person's name; `null` for a UPI ID. */
    private fun printedName(text: String): OwnerName? =
        if (Counterparty.isVpa(text)) null else OwnerName.of(text, titles)

    private fun payeeKey(text: String): String =
        if (Counterparty.isVpa(text)) text.lowercase() else Counterparty.compact(text)

    private companion object {
        /** Titles every region's banks may print, in English. Packs add their own. */
        val GENERIC_TITLES = setOf("mr", "mrs", "ms", "miss", "mx", "dr", "prof", "master", "mstr")
    }
}

/**
 * A person's name as words, lower case, titles left out: `"MR ARJUN K. MEHTA"` is
 * `[arjun, k, mehta]`.
 */
internal class OwnerName private constructor(val parts: List<String>) {

    /** The parts glued together: what an exact match compares. */
    val key: String = parts.joinToString("")

    /** Letters only: an account descriptor ("A/c XX8367") matches only exactly. */
    private val isWords: Boolean = parts.none { part -> part.any(Char::isDigit) }

    /** The first part, when it is a word rather than an initial. */
    val first: String? = parts.first().takeIf { it.length > 1 && isWords }

    /**
     * Whether [printed] is how a bank may print this full name: every printed part is a different
     * one of its parts, in any order, whole, as an initial, or (the last printed part of a long
     * name) cut off; at least one part is whole, and at least two are printed. A printed initial
     * this name lacks is allowed when two parts match whole. A name glued
     * together and cut off ("ARJUNKUMARMEH") counts when it is long enough to be a name cut at a
     * field's width. A one-word name matches only exactly.
     */
    fun isPrintedAs(printed: OwnerName): Boolean {
        val comparable = parts.size >= 2 && isWords && printed.isWords
        val gluedCut = printed.key.length >= MIN_GLUED_CUT && printed.key.length < key.length &&
            key.startsWith(printed.key)
        val cutAllowed = printed.parts.sumOf { it.length } + printed.parts.size - 1 >= MIN_CUT_NAME
        return comparable && (gluedCut || (printed.parts.size >= 2 && Matching(printed.parts, cutAllowed).matches()))
    }

    /** Pairs each printed part with a different part of this name, trying every order. */
    private inner class Matching(val printed: List<String>, val cutAllowed: Boolean) {
        private val used = BooleanArray(parts.size)

        fun matches(): Boolean = assign(index = 0, whole = 0, skipped = 0)

        private fun assign(index: Int, whole: Int, skipped: Int): Boolean {
            if (index == printed.size) return whole >= 1 && (skipped == 0 || whole >= 2)
            val part = printed[index]
            // A middle initial the known name lacks ("ARJUN K MEHTA" for Arjun Mehta).
            val skip = part.length == 1 && assign(index + 1, whole, skipped + 1)
            return skip || parts.indices.any { i -> !used[i] && tryPart(i, part, index, whole, skipped) }
        }

        private fun tryPart(i: Int, part: String, index: Int, whole: Int, skipped: Int): Boolean {
            val own = parts[i]
            val exact = part == own && part.length > 1
            val initial = part.length == 1 && own.startsWith(part)
            val cut = index == printed.lastIndex && cutAllowed && part.length >= MIN_CUT_PART &&
                part.length < own.length && own.startsWith(part)
            if (!exact && !initial && !cut) return false
            used[i] = true
            val ok = assign(index + 1, if (exact) whole + 1 else whole, skipped)
            used[i] = false
            return ok
        }
    }

    companion object {
        /** A cut-off last part keeps at least this many letters. */
        private const val MIN_CUT_PART = 3

        /** Banks cut names at a field's width: a shorter printed name wasn't cut. */
        private const val MIN_CUT_NAME = 12

        /** The same for a name printed without spaces. */
        private const val MIN_GLUED_CUT = 12

        fun of(text: String, titles: Set<String>): OwnerName? {
            val words = text.lowercase().split(NOT_NAME).filter { it.isNotEmpty() }
            val parts = words.dropWhile { it in titles }
            return if (parts.isEmpty()) null else OwnerName(parts)
        }

        private val NOT_NAME = Regex("""[^\p{L}\p{N}]+""")
    }
}

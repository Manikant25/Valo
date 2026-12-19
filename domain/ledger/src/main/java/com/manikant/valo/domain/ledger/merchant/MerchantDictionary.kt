package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.core.model.Merchant
import com.manikant.valo.domain.regions.ActiveRegions

/**
 * Known merchants by every key their names and aliases clean up to ([MerchantAliases]).
 *
 * A printing matches a merchant whose key equals its own. Failing that, it matches by prefix,
 * which descriptors need (`SWIGGYINSTAMAR*BLR` is truncated, `bigbasket.blr@okaxis` carries a
 * city): the one merchant whose key the printing starts, if the printing has at least
 * [MIN_PRINTED_PREFIX] characters, else the longest merchant key of at least [MIN_KNOWN_PREFIX]
 * characters that starts the printing. Shorter keys (`ola`, `jio`) only match exactly, so they
 * never swallow other names.
 */
class MerchantDictionary(val merchants: List<Merchant>, val aliases: MerchantAliases = MerchantAliases()) {

    private val byKey: Map<String, Merchant> = buildMap {
        merchants.forEach { merchant ->
            (listOf(merchant.displayName, merchant.id) + merchant.aliases).mapNotNull(aliases::clean)
                .forEach { putIfAbsent(it.key, merchant) }
        }
    }

    private val keysLongestFirst = byKey.keys.sortedWith(compareByDescending<String> { it.length }.thenBy { it })

    fun lookup(printed: PrintedName): Merchant? = lookup(printed.key)

    fun lookup(key: String): Merchant? = byKey[key]
        ?: key.takeIf { it.length >= MIN_PRINTED_PREFIX }?.let { printed ->
            byKey.filterKeys { it.startsWith(printed) }.values.distinct().singleOrNull()
        }
        ?: keysLongestFirst.firstOrNull { it.length >= MIN_KNOWN_PREFIX && key.startsWith(it) }?.let(byKey::getValue)

    companion object {
        /** A known key at least this long may match a longer printing that starts with it. */
        const val MIN_KNOWN_PREFIX = 6

        /** A printing at least this long may match the one known key it starts (a truncated descriptor). */
        const val MIN_PRINTED_PREFIX = 6

        /** The active region packs' seed merchants, cleaned with their aliases rules. */
        fun of(regions: ActiveRegions): MerchantDictionary =
            MerchantDictionary(regions.merchantSeeds, MerchantAliases(regions))

        val EMPTY = MerchantDictionary(emptyList())
    }
}

package com.manikant.valo.domain.ledger.merchant

/**
 * The one name a merchant nobody's dictionary knows is shown by, everywhere and in every period,
 * from all the ways the whole ledger printed it (and the user's rule for it, if one matched).
 *
 * Sources print names badly in fixed ways: descriptors are cut short (`UDUPITIFFINHOU*JPR`),
 * squashed (`HIGHWAYFUELS*BLR`) and upper case; UPI IDs are a handle's local part. So the name is
 * the best printing, not the most frequent one or the one in the period asked about:
 * 1. a written name over a UPI ID ("Ravi Kumar", not `ravikumar.rent@…`);
 * 2. the longest key: a truncated printing is a prefix of the full one;
 * 3. then the one with its words apart ("Highway Fuels" over "Highwayfuels");
 * 4. then one that keeps its own mixed case ("QuickBasket" over "Quickbasket");
 * 5. then the most printed, then the first alphabetically, so the choice never depends on order.
 *
 * Nothing is invented: when every printing is squashed or cut short, so is the name. Only a
 * dictionary entry or the user can say more. More printings can only improve the name, so it
 * settles once the ledger has seen the merchant's best printing.
 */
internal object MerchantNames {

    /** The best of [printings] (each printing once per time it was seen), or null if there are none. */
    fun best(printings: List<PrintedName>): PrintedName? = printings
        .groupingBy { it }.eachCount().entries
        .sortedWith(
            compareBy<Map.Entry<PrintedName, Int>> { it.key.isVpa }
                .thenByDescending { it.key.key.length }
                .thenByDescending { it.key.display.count { c -> c == ' ' } }
                .thenByDescending { it.key.keepsCase() }
                .thenByDescending { it.value }
                .thenBy { it.key.display },
        )
        .firstOrNull()?.key

    /** Printed in mixed case within a word after the first letter: the merchant's own spelling. */
    private fun PrintedName.keepsCase(): Boolean =
        display.split(' ').any { word -> word.drop(1).any { it.isUpperCase() } }
}

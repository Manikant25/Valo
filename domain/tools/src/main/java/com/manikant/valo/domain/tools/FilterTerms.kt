package com.manikant.valo.domain.tools

import com.manikant.valo.domain.ledger.merchant.BillKinds
import com.manikant.valo.domain.ledger.merchant.Categories
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Words people use for a kind of spending, and the exact filter they stand for (PROJECT §7:
 * fuzzy words become exact filters before a tool runs). Entries with the same [concept] are one
 * term, so a region pack adds its own words and merchants to the core's ("gaadi" and FASTag to
 * "car").
 *
 * An entry with no categories and no merchants only claims its words, so a shorter term inside
 * them doesn't match ("card bill" isn't a utility bill). The [EXCEPT] concept marks a question
 * that leaves something out.
 */
data class FilterTerm(
    /** Stable id shared by the core and the packs: `"food"`, `"car"`. */
    val concept: String,
    /** Words and phrases as people type them, in any script; case doesn't matter. */
    val phrases: List<String>,
    val categories: List<String> = emptyList(),
    /** Merchant names, matched as a `merchants` filter value matches them. */
    val merchants: List<String> = emptyList(),
) {
    init {
        require(categories.all(Categories::isValid)) { "$concept: unknown category in $categories" }
    }

    companion object {
        /** The concept of words that leave something out ("except", "not counting"). */
        const val EXCEPT = "except"

        /** The concept of a kind of bill: `bill:electricity` ([BillKinds]). */
        const val BILL_CONCEPT = "bill:"
    }
}

/**
 * The region-neutral terms, in English. Single-category entries are here too: they claim their
 * words before a shorter, fuzzier term can ("food delivery" is not all "food").
 */
object CoreTerms {
    /** A term for one [BillKinds] kind: bills and utilities, until [TermResolver] knows the payees. */
    private fun billTerm(kind: String, vararg phrases: String) =
        FilterTerm(FilterTerm.BILL_CONCEPT + kind, phrases.toList(), listOf(Categories.BILLS_UTILITIES))

    val ALL: List<FilterTerm> = with(Categories) {
        listOf(
            FilterTerm("food", listOf("food", "foods", "meals"), listOf(FOOD_DELIVERY, DINING_OUT, GROCERIES)),
            FilterTerm(
                "eating_out",
                listOf("eating out", "eat out", "dining out", "dine out", "restaurant", "restaurants", "cafe", "cafes"),
                listOf(DINING_OUT),
            ),
            FilterTerm(
                "food_delivery",
                listOf(
                    "food delivery",
                    "food deliveries",
                    "food order",
                    "food orders",
                    "takeaway",
                    "takeaways",
                    "takeout",
                    "ordering in",
                ),
                listOf(FOOD_DELIVERY),
            ),
            FilterTerm("groceries", listOf("grocery", "groceries", "supermarket"), listOf(GROCERIES)),
            FilterTerm("going_out", listOf("going out", "nights out"), listOf(DINING_OUT, ENTERTAINMENT)),
            FilterTerm("car", listOf("car", "cars", "vehicle", "vehicles", "driving"), listOf(FUEL)),
            FilterTerm("fuel", listOf("fuel", "petrol", "diesel"), listOf(FUEL)),
            FilterTerm("transport", listOf("transport", "commute", "cab", "cabs", "taxi", "taxis"), listOf(TRANSPORT)),
            FilterTerm("bills", listOf("bills", "utilities"), listOf(BILLS_UTILITIES)),
            // One kind of bill each: [TermResolver] narrows them to the user's payees of that kind.
            billTerm(BillKinds.ELECTRICITY, "electricity", "electric bill", "power bill", "light bill"),
            billTerm(BillKinds.WATER, "water bill", "water bills"),
            billTerm(BillKinds.GAS, "gas bill", "gas bills", "cooking gas", "lpg"),
            billTerm(
                BillKinds.PHONE,
                "phone bill",
                "phone bills",
                "mobile bill",
                "mobile bills",
                "recharge",
                "recharges",
            ),
            billTerm(BillKinds.INTERNET, "internet", "broadband", "wifi", "wi fi", "internet bill", "broadband bill"),
            billTerm(BillKinds.TV, "dth", "tv bill", "cable bill"),
            FilterTerm("rent", listOf("rent"), listOf(RENT)),
            FilterTerm("emi", listOf("emi", "emis", "loan", "loans"), listOf(EMI_LOANS)),
            FilterTerm("subscriptions", listOf("subscription", "subscriptions", "streaming"), listOf(SUBSCRIPTIONS)),
            FilterTerm(
                "health",
                listOf("health", "medical", "medicine", "medicines", "doctor", "pharmacy", "hospital"),
                listOf(HEALTH),
            ),
            FilterTerm(
                "education",
                listOf("education", "school", "school fees", "college", "college fees", "tuition"),
                listOf(EDUCATION),
            ),
            FilterTerm(
                "travel",
                listOf("travel", "flight", "flights", "hotel", "hotels", "holiday", "holidays", "vacation"),
                listOf(TRAVEL),
            ),
            FilterTerm("entertainment", listOf("entertainment", "movies", "movie", "cinema"), listOf(ENTERTAINMENT)),
            FilterTerm("shopping", listOf("shopping", "clothes"), listOf(SHOPPING)),
            FilterTerm("fees", listOf("fees", "late fees", "charges", "bank charges"), listOf(FEES_INTEREST)),
            // A card's bill is what the card is owed, not a utility bill.
            FilterTerm("card_bill", listOf("card bill", "card bills", "credit card bill", "credit card bills")),
            FilterTerm(
                FilterTerm.EXCEPT,
                listOf(
                    "except", "excluding", "without", "apart from", "other than", "not counting", "besides", "minus",
                    "but not",
                ),
            ),
        )
    }
}

/**
 * A term found in a question, with the filter it stands for. Merchants the user has never paid
 * are already left out. [excluded] holds the values the user took out with the filter chip.
 */
data class ResolvedTerm(
    val concept: String,
    /** The words as the question wrote them. */
    val phrase: String,
    val categories: List<String>,
    val merchants: List<String>,
    val excluded: Set<String> = emptySet(),
    /**
     * The kind of bill the term names when the ledger has no payee of that kind ([BillKinds]):
     * "electricity" on a ledger with only phone and internet bills. The tools say none was found.
     */
    val noneOfKind: String? = null,
) {
    /** Every value the term stands for, excluded or not, categories first. */
    val values: List<String> get() = categories + merchants

    val includedCategories: List<String> get() = categories.filter { it !in excluded }

    val includedMerchants: List<String> get() = merchants.filter { it !in excluded }

    /** Whether the user should see and be able to edit what it stood for: more than one value, or an edit. */
    val fuzzy: Boolean get() = values.size > 1 || excluded.isNotEmpty()

    /** The filter it stands for now, as the model should write it. */
    fun filterJson(): JsonObject = buildJsonObject {
        if (includedCategories.isNotEmpty()) put(FilterKey.CATEGORIES.wire, strings(includedCategories))
        if (includedMerchants.isNotEmpty()) put(FilterKey.MERCHANTS.wire, strings(includedMerchants))
    }

    private fun strings(values: List<String>) = JsonArray(values.map(::JsonPrimitive))
}

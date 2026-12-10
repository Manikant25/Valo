package com.manikant.valo.domain.ledger.merchant

/**
 * Whether a payee is a person rather than a business, for P2P labels ("rent? family?"). A
 * heuristic, only used for parties no rule or dictionary entry knows:
 * - a printed name of two or three plain words with no business word ("Ravi Kumar", not
 *   "Annapurna Kirana Store" or "Sharma Chai Tapri");
 * - with only UPI IDs, one whose local part is dotted plain words: `anil.sharma61`, `ravi.kumar`.
 */
internal object PersonNames {

    private val BUSINESS_WORDS = setOf(
        "store", "stores", "mart", "express", "house", "pharmacy", "pharma", "chemist", "medical", "medicals",
        "cinema", "cinemas", "broadband", "board", "school", "college", "academy", "institute", "classes", "agency",
        "studio", "studios", "labs", "lab", "media", "services", "service", "foods", "food", "fuels", "fuel", "petro",
        "petroleum", "petrol", "canteen", "mess", "books", "bookstore", "recharge", "rail", "metro", "vegetables",
        "fruits", "textiles", "infotech", "finance", "bank", "card", "hospital", "clinic", "cafe", "restaurant",
        "hotel", "dhaba", "bakery", "sweets", "traders", "trading", "enterprises", "enterprise", "electricals",
        "electronics", "motors", "garage", "salon", "kirana", "general", "tea", "chai", "tapri", "dairy", "milk",
        "centre", "center", "gym", "fitness", "tutorials", "solutions", "technologies", "tech", "systems",
        "industries", "company", "corp", "llp", "pvt", "ltd", "limited", "online", "shop", "bazaar", "bazar",
        "market", "supermarket", "fresh", "travels", "tours", "cabs", "taxi", "parking", "toll", "fastag", "gas",
        "power", "water", "electricity", "telecom", "mobile", "digital", "cloud", "pro", "premium", "club", "bar",
        "kitchen", "biryani", "pizza", "burger", "juice", "tiffin", "wines", "pump", "diagnostics", "insurance",
        "ventures", "global", "international", "group", "associates", "consultancy", "mandi", "provisions",
        "stationery", "hardware", "jewellers", "furniture", "home", "loans", "loan", "society",
    )

    private val NAME_WORD = Regex("""^\p{L}{2,}$""")
    private const val MAX_NAME_WORDS = 3

    fun looksLikePerson(names: List<PrintedName>): Boolean {
        val written = names.filter { !it.isVpa }
        return if (written.isNotEmpty()) written.any(::personName) else names.any(::personName)
    }

    /** A cleaned UPI ID shows its local part's dotted tokens as words: `anil.sharma61` → "Anil Sharma". */
    private fun personName(name: PrintedName): Boolean {
        val words = name.display.lowercase().split(' ').filter { it.isNotEmpty() }
        return words.size in 2..MAX_NAME_WORDS && words.all { NAME_WORD.matches(it) } &&
            words.none { it in BUSINESS_WORDS }
    }
}

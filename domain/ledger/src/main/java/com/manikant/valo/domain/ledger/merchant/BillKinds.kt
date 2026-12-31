package com.manikant.valo.domain.ledger.merchant

/**
 * The kinds of bill inside *bills and utilities* (#270), so "when did I last pay the electricity
 * bill" means the electricity payees, not the latest phone recharge. A region pack says the kind
 * of each biller it knows (BESCOM: electricity, Airtel: phone); for a payee no pack knows,
 * [fromName] reads plain English words in its name ("City Power Board": electricity). A user who
 * disagrees tags the payee with their own category, and their tag wins in a question.
 */
object BillKinds {
    const val ELECTRICITY = "electricity"
    const val WATER = "water"
    const val GAS = "gas"
    const val PHONE = "phone"
    const val INTERNET = "internet"
    const val TV = "tv"

    val ALL: List<String> = listOf(ELECTRICITY, WATER, GAS, PHONE, INTERNET, TV)

    /** Each kind's bills as an answer writes them: "I couldn't find any electricity bills". */
    fun bills(kind: String): String = when (kind) {
        PHONE -> "phone bills or recharges"
        TV -> "TV bills"
        else -> "$kind bills"
    }

    /**
     * The kind of bill a payee's [name] says, in English, or null when it says none. Region words
     * (a local word for electricity) belong in the packs' biller lists.
     */
    fun fromName(name: String): String? {
        val words = name.lowercase()
        return NAME_WORDS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(words) }?.second
    }

    private val NAME_WORDS: List<Pair<Regex, String>> = listOf(
        Regex("""\b(?:electric\w*|power|energy)\b""") to ELECTRICITY,
        Regex("""\bwater\b""") to WATER,
        Regex("""\bgas\b""") to GAS,
        Regex("""\b(?:broadband|fiber|fibre|fibernet|internet|wi-?fi)\b""") to INTERNET,
        Regex("""\b(?:dth|tv|television|cable)\b""") to TV,
        Regex("""\b(?:mobile|telecom|cellular|prepaid|postpaid|recharge)\b""") to PHONE,
    )
}

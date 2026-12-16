package com.manikant.valo.packs.india

/**
 * Indian banks by DLT sender code (the entity part of `VM-HDFCBK-S`), and the short name people
 * call each by: labels read "Kotak Bank ••2235" and "Kotak Card ••1049". A bank that sends from
 * several codes lists each. A sender not listed here keeps its code in the label until the user
 * renames the instrument.
 */
internal object IndiaBanks {

    private val BANKS: Map<String, List<String>> = mapOf(
        "HDFC" to listOf("HDFCBK"),
        "Axis" to listOf("AXISBK"),
        "ICICI" to listOf("ICICIB", "ICICIT"),
        "SBI" to listOf("SBIINB", "SBIPSG", "SBIUPI", "CBSSBI", "ATMSBI", "SBICRD"),
        "Kotak" to listOf("KOTAKB", "KOTAKM"),
        "PNB" to listOf("PNBSMS", "PUNBNK"),
        "BoB" to listOf("BOBTXN", "BOBSMS", "BOBCRD"),
        "Canara" to listOf("CANBNK"),
        "Union" to listOf("UNIONB", "UBININ"),
        "Yes" to listOf("YESBNK"),
        "IDFC First" to listOf("IDFCFB"),
        "IndusInd" to listOf("INDUSB", "INDUSI"),
        "AU" to listOf("AUBANK"),
        "Federal" to listOf("FEDBNK"),
        "RBL" to listOf("RBLBNK", "RBLCRD"),
        "Bank of India" to listOf("BOIIND"),
        "Indian Bank" to listOf("INDBNK"),
        "IOB" to listOf("IOBCHN"),
        "Central Bank" to listOf("CENTBK"),
        "UCO" to listOf("UCOBNK"),
        "IDBI" to listOf("IDBIBK"),
        "Bandhan" to listOf("BDNBNK"),
        "South Indian Bank" to listOf("SIBSMS"),
        "Karur Vysya" to listOf("KVBANK"),
    )

    val BY_SENDER: Map<String, String> = buildMap {
        BANKS.forEach { (name, codes) ->
            codes.forEach { code -> check(put(code, name) == null) { "duplicate $code" } }
        }
    }
}

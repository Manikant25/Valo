package com.manikant.valo.packs.india

import com.manikant.valo.domain.regions.ChatTerm

/**
 * The India pack's words for kinds of spending, in Hinglish and Hindi, and the merchants that
 * belong to the core's concepts here: tolls, parking, car makers' workshops and a car insurer
 * for "car". Merchant names match a seed merchant's id or the start of a printed payee.
 */
internal object IndiaChatTerms {
    val ALL: List<ChatTerm> = listOf(
        ChatTerm("food", listOf("khana", "khaana", "khane", "khaane", "खाना", "खाने")),
        ChatTerm(
            "eating_out",
            listOf("bahar khana", "bahar khane", "bahar ka khana", "bahar ke khane", "baahar khana", "बाहर का खाना"),
            listOf("dining_out"),
        ),
        ChatTerm("groceries", listOf("kirana", "kiraana", "ration", "sabzi", "sabji", "किराना", "राशन")),
        ChatTerm(
            "car",
            // Both spellings of ड़: with a combining nukta and precomposed.
            listOf("gaadi", "gadi", "gaari", "गाड़ी", "गाड़ी"),
            merchants = listOf(
                "FASTag",
                "Park Plus",
                "Maruti Suzuki",
                "Hyundai Motor",
                "Tata Motors",
                "Toyota Kirloskar",
                "Honda Cars",
                "Kia India",
                "Acko",
            ),
        ),
        ChatTerm("fuel", listOf("पेट्रोल", "डीज़ल")),
        ChatTerm("rent", listOf("kiraya", "kiraaya", "किराया")),
        ChatTerm("emi", listOf("kist", "kisht", "किस्त")),
        ChatTerm("health", listOf("dawai", "dawa", "davai", "दवाई", "दवा")),
        // A card's bill in Hinglish is what the card is owed, not a utility bill.
        ChatTerm("card_bill", listOf("card ka bill", "card ke bill")),
        ChatTerm("except", listOf("ke alawa", "ke alaava", "chhod ke", "chhodke", "ko chhodkar", "के अलावा")),
    )
}

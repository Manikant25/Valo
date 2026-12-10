package com.manikant.valo.capture.quickadd

import com.manikant.valo.core.model.InstrumentType

/**
 * The words quick-add understands, in English and common romanised Hindi. Deterministic on
 * purpose: the same sentence always gives the same draft, and anything unclear lowers the
 * confidence so the confirm sheet asks instead of guessing.
 */
internal object QuickAddVocabulary {

    /** Money leaving the user. */
    val debitVerbs = setOf(
        "gave", "give", "given", "paid", "pay", "spent", "spend", "bought", "buy", "sent", "send",
        "lent", "lend", "transferred", "transfer", "donated", "tipped", "kharcha", "kharche",
        "diye", "diya", "di", "bheje", "bheja",
    )

    /** Money reaching the user. */
    val creditVerbs = setOf(
        "received", "receive", "got", "get", "earned", "borrowed", "collected",
        "mila", "mile", "mili", "aaye", "aaya", "liye", "liya",
    )

    /** Credit verbs that are not verbs after a [purposeBefore] word: "milk ke liye" is "for milk". */
    val purposeVerbExceptions = setOf("liye")

    val refundWords = setOf("refund", "refunded", "cashback")
    val atmWords = setOf("atm", "withdrew", "withdrawn", "withdrawal", "withdraw")
    val incomeNouns = setOf("salary", "income", "stipend", "bonus", "interest")

    /** "to Raju", "at Chai Corner", "Raju ko" (Hinglish, before the name). */
    val payeeAfter = setOf("to", "at")
    val payeeBefore = setOf("ko")

    /** "from Amit", "Amit se". */
    val payerAfter = setOf("from")
    val payerBefore = setOf("se")

    /** "for milk", "on chai". */
    val purposeAfter = setOf("for", "on")

    /** "milk ke liye". */
    val purposeBefore = setOf("ke")

    val yesterday = setOf("yesterday")
    val today = setOf("today", "aaj")

    /** Words that end a name or purpose phrase. */
    val phraseStops = setOf(
        "for", "on", "to", "at", "from", "via", "by", "using", "with", "in", "through", "and", "ko", "se",
        "ke", "liye", "today", "yesterday", "aaj",
    )

    /** Words that carry no meaning of their own here. */
    val fillers = setOf(
        "i", "me", "my", "we", "a", "an", "the", "of", "just", "had", "have", "has", "was", "is",
        "maine", "mene", "ne", "ka", "ki", "ke", "liye", "hai", "tha",
    )

    /** Payment-mode words; [paymentMode] reads them. */
    val modeWords = setOf("cash", "upi", "lite", "card", "credit", "debit", "cc", "dc", "wallet", "bnpl", "paylater")

    /** Words that are never part of a name or purpose. */
    val notInPhrases: Set<String> = phraseStops + modeWords + debitVerbs + creditVerbs + today + yesterday

    /** The first mode with all words of one of its phrases present; more specific phrases come first. */
    fun paymentMode(words: List<String>): InstrumentType? =
        paymentModes.firstOrNull { (_, phrases) -> phrases.any { words.containsAll(it) } }?.first

    private val paymentModes: List<Pair<InstrumentType, List<Set<String>>>> = listOf(
        InstrumentType.UPI_LITE to listOf(setOf("upi", "lite")),
        InstrumentType.UPI_HANDLE to listOf(setOf("upi")),
        InstrumentType.CASH to listOf(setOf("cash")),
        InstrumentType.CREDIT_CARD to listOf(setOf("cc"), setOf("credit", "card")),
        InstrumentType.DEBIT_CARD to listOf(setOf("dc"), setOf("debit", "card")),
        InstrumentType.WALLET to listOf(setOf("wallet")),
        InstrumentType.BNPL to listOf(setOf("bnpl"), setOf("paylater")),
    )
}

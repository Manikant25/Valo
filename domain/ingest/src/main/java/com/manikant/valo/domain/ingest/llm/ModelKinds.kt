package com.manikant.valo.domain.ingest.llm

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.regions.StoredValueRail

/**
 * Settles the kind of a message the model read, from words the message prints (#298 follow-up).
 * The ledger takes failed, reversal, refund, fee, interest and EMI from the parser (KindClassifier),
 * and the model often calls those, and a payment to a card bill or a wallet load, plain income or a
 * purchase. On the 300-message extraction set it got the kind of 79% of transactions right.
 *
 * Only what the text states is used, first match wins:
 * 1. a debit that says it failed (`FAILED`, declined, unsuccessful) is [TxnKind.FAILED];
 * 2. a credit that says it's a reversal (reversed, or a region's reversal code) is
 *    [TxnKind.REVERSAL], one that says refund is [TxnKind.REFUND], one that says interest
 *    (`INT.PD`) is [TxnKind.INTEREST];
 * 3. a credit that says it's a payment towards a card or pay-later bill, or a credit to a credit
 *    card that names no other party, is a [TxnKind.CARD_BILL_PAYMENT]: a card doesn't earn income;
 * 4. a debit to a stored-value balance (a wallet, an add-money handle, a region's stored-value
 *    rail by name or handle) is a [TxnKind.TOPUP], and one to a credit card payee a
 *    [TxnKind.CARD_BILL_PAYMENT].
 *
 * Otherwise the model's kind stands, except [TxnKind.INTERNAL_TRANSFER]: whether the other party
 * is the user's own account isn't in one message, and the ledger keeps a parser's transfer as it
 * is, so a payment to a stranger the model called a transfer would drop out of spending. It
 * becomes a plain purchase or income, and the ledger finds real moves between the user's own
 * accounts from structure (both legs, the user's own payees).
 */
class ModelKinds(
    /** The active packs' reversal codes, beyond "reversed". */
    private val reversalWords: List<Regex> = emptyList(),
    /** The active packs' stored-value rails: a payee or handle that loads one is a top-up. */
    private val storedValues: List<StoredValueRail> = emptyList(),
) {
    constructor(regions: ActiveRegions) : this(regions.reversalWords, regions.storedValues)

    fun settle(said: TxnKind?, direction: Direction, text: String, merchant: String?): TxnKind {
        val stated = when (direction) {
            Direction.DEBIT -> debit(text, merchant)
            Direction.CREDIT -> credit(text, merchant)
        }
        val generic = if (direction == Direction.DEBIT) TxnKind.PURCHASE else TxnKind.INCOME
        // Whether the other party is the user isn't in the message: a guess the ledger would keep
        // (KindClassifier takes a non-generic hint as it is) is left to its structure instead.
        return stated ?: said?.takeUnless { it == TxnKind.INTERNAL_TRANSFER } ?: generic
    }

    private fun debit(text: String, merchant: String?): TxnKind? = when {
        FAILED.containsMatchIn(text) -> TxnKind.FAILED
        merchant == null -> null
        TOPUP_PAYEE.containsMatchIn(merchant) || loadsStoredValue(merchant) -> TxnKind.TOPUP
        CARD.containsMatchIn(merchant) -> TxnKind.CARD_BILL_PAYMENT
        else -> null
    }

    private fun credit(text: String, merchant: String?): TxnKind? = when {
        REVERSAL.containsMatchIn(text) || reversalWords.any { it.containsMatchIn(text) } -> TxnKind.REVERSAL
        REFUND.containsMatchIn(text) -> TxnKind.REFUND
        INTEREST.containsMatchIn(text) -> TxnKind.INTEREST
        BILL_PAID.containsMatchIn(text) -> TxnKind.CARD_BILL_PAYMENT
        merchant == null && CARD.containsMatchIn(text) -> TxnKind.CARD_BILL_PAYMENT
        else -> null
    }

    /** The payee names a stored-value rail, or is a handle whose local part loads one. */
    private fun loadsStoredValue(payee: String): Boolean = storedValues.any { rail ->
        rail.payeeName.matches(payee.trim()) || rail.handlePrefixes.any { payee.trim().lowercase().startsWith("$it@") }
    }

    private companion object {
        fun words(pattern: String) = Regex("""(?<![a-z])(?:$pattern)""", RegexOption.IGNORE_CASE)

        val FAILED = words("""fail|declined|unsuccessful""")
        val REVERSAL = words("""revers""")
        val REFUND = words("""refund""")
        val INTEREST = words("""interest|int\.?\s*pd(?![a-z])""")

        /** A payment to a card or pay-later bill, whoever the message names. */
        val BILL_PAID = words(
            """towards\s+your\s+[\w .&-]{0,40}?bill""" +
                """|payment\s+(?:of\s+)?.{0,40}?credited\s+to\s+your\s+[\w .&-]{0,40}?card""",
        )

        /** A credit card on the receiving end of a credit, or named as a payee. */
        val CARD = words("""credit\s*card|card\s*(?:ending|no\.?|xx)|cardmember""")

        /** A payee that is a wallet or balance load, not a shop. */
        val TOPUP_PAYEE = words("""add\s*money|addmoney|wallet|top[\s-]?up""")
    }
}

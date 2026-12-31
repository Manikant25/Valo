package com.manikant.valo.domain.ingest.llm

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind

/**
 * Settles the kind of a message the model read, from words the message prints (#298 follow-up).
 * The ledger takes failed, reversal, refund, fee, interest and EMI from the parser (KindClassifier),
 * and the model often calls those, and a payment to a card bill or a wallet load, plain income or a
 * purchase. On the 300-message extraction set it got the kind of 79% of transactions right.
 *
 * Only what the text states is used, first match wins:
 * 1. a debit that says it failed (`FAILED`, declined, unsuccessful) is [TxnKind.FAILED];
 * 2. a credit that says it's a reversal (`UPI-REV`, reversed) is [TxnKind.REVERSAL], one that says
 *    refund is [TxnKind.REFUND], one that says interest (`INT.PD`) is [TxnKind.INTEREST];
 * 3. a credit that says it's a payment towards a card or pay-later bill, or a credit to a credit
 *    card that names no other party, is a [TxnKind.CARD_BILL_PAYMENT]: a card doesn't earn income;
 * 4. a debit to a UPI Lite or wallet load handle (`upilite@`, `addmoney@`, a "… wallet" payee) is a
 *    [TxnKind.TOPUP], and one to a credit card payee a [TxnKind.CARD_BILL_PAYMENT].
 *
 * Otherwise the model's kind stands, except [TxnKind.INTERNAL_TRANSFER]: whether the other party
 * is the user's own account isn't in one message, and the ledger keeps a parser's transfer as it
 * is, so a payment to a stranger the model called a transfer would drop out of spending. It
 * becomes a plain purchase or income, and the ledger finds real moves between the user's own
 * accounts from structure (both legs, the user's own payees).
 */
object ModelKinds {

    private fun words(pattern: String) = Regex("""(?<![a-z])(?:$pattern)""", RegexOption.IGNORE_CASE)

    private val FAILED = words("""fail|declined|unsuccessful""")
    private val REVERSAL = words("""upi[\s-]?rev(?![a-z])|revers""")
    private val REFUND = words("""refund""")
    private val INTEREST = words("""interest|int\.?\s*pd(?![a-z])""")

    /** A payment to a card or pay-later bill, whoever the message names. */
    private val BILL_PAID = words(
        """towards\s+your\s+[\w .&-]{0,40}?bill""" +
            """|payment\s+(?:of\s+)?.{0,40}?credited\s+to\s+your\s+[\w .&-]{0,40}?card""",
    )

    /** A credit card on the receiving end of a credit, or named as a payee. */
    private val CARD = words("""credit\s*card|card\s*(?:ending|no\.?|xx)|cardmember""")

    /** A payee that is a UPI Lite or wallet load, not a shop. */
    private val TOPUP_PAYEE = words("""upi\s*lite|upilite|add\s*money|addmoney|wallet|top[\s-]?up""")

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
        TOPUP_PAYEE.containsMatchIn(merchant) -> TxnKind.TOPUP
        CARD.containsMatchIn(merchant) -> TxnKind.CARD_BILL_PAYMENT
        else -> null
    }

    private fun credit(text: String, merchant: String?): TxnKind? = when {
        REVERSAL.containsMatchIn(text) -> TxnKind.REVERSAL
        REFUND.containsMatchIn(text) -> TxnKind.REFUND
        INTEREST.containsMatchIn(text) -> TxnKind.INTEREST
        BILL_PAID.containsMatchIn(text) -> TxnKind.CARD_BILL_PAYMENT
        merchant == null && CARD.containsMatchIn(text) -> TxnKind.CARD_BILL_PAYMENT
        else -> null
    }
}

package com.manikant.valo.core.model

/** Where a description of a transaction came from. */
enum class SourceType { SMS, NOTIFICATION, STATEMENT, SHARE, QUICK_ADD }

/** Which part of the pipeline turned the source into fields. */
enum class ParsedBy { TEMPLATE, LEARNED_TEMPLATE, LLM, STATEMENT, USER }

/** One source describing a [Transaction]; a transaction can have several (SMS + notification + statement). */
data class TxnSource(
    val transactionId: String,
    val sourceType: SourceType,
    /** The [RawMessage.id] or statement line id this came from. */
    val rawRef: String,
    val parsedBy: ParsedBy,
)

enum class LinkType {
    /** Card bill payment ↔ the card cycle it pays. */
    BILL_PAYMENT_FOR_CYCLE,

    /** Refund → the purchase it refunds. */
    REFUND_OF,

    /** Reversal → the failed debit it cancels. */
    REVERSAL_OF,

    /** The two legs of an internal transfer between own instruments. */
    TRANSFER_PAIR,
}

/** A directed relation between two transactions, e.g. a refund and its purchase. */
data class TxnLink(val fromId: String, val toId: String, val linkType: LinkType)

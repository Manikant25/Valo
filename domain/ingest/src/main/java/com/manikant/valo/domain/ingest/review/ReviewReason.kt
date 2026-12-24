package com.manikant.valo.domain.ingest.review

/** Why a message waits for the user instead of reaching the ledger. */
enum class ReviewReason {
    /** It reads like a transaction, but no template knows the format and no model is available. */
    NO_PARSER,

    /** No rule recognised the message, but it has a money verb and a number. */
    UNCLASSIFIED,

    /** The classifier says transaction; the extractor says no money moved. */
    EXTRACTOR_SAYS_NOT_TRANSACTION,

    /** The model gave no usable answer: it timed out, or its reply wasn't the JSON asked for. */
    MODEL_NO_ANSWER,

    /** The extractor returned a value that isn't an amount, a date or four digits. */
    UNREADABLE_EXTRACTION,

    /** The text says the payment failed (or was reversed), but the reading has the other direction. */
    OUTCOME_CONFLICT,

    AMOUNT_NOT_IN_TEXT,
    DATE_NOT_IN_TEXT,
    BALANCE_NOT_IN_TEXT,
    ACCOUNT_NOT_IN_TEXT,
    MERCHANT_NOT_IN_TEXT,
    REFERENCE_NOT_IN_TEXT,

    /** The running balance doesn't follow from the previous or next message for the same account. */
    BALANCE_DOES_NOT_ADD_UP,

    /** Confidence fell below the review threshold. */
    LOW_CONFIDENCE,

    /**
     * A built-in SMS format read the message, but the sender isn't one the format's region pack
     * expects for it (a phone number, an unknown or promotional ID, another bank's code): it may
     * be spoofed, so it waits for the user however well it reads.
     */
    UNEXPECTED_SENDER,
}

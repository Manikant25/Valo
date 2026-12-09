package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money
import kotlinx.datetime.LocalDate

/** What kind of message a [RawMessage] is, decided before any field extraction. */
enum class MessageClass {
    TRANSACTION,
    OTP,
    PROMO,
    STATEMENT_GENERATED,
    MANDATE,
    BALANCE_INFO,
    COLLECT_REQUEST,
    SCAM,
    OTHER,
}

/**
 * The fields read from one message: the Kotlin side of the extraction schema
 * (`evals/spikes/prompts/extraction_schema.json`), with amounts already parsed into [Money].
 * Every parser (template, learned template, LLM) produces this, and the validator checks it
 * against the source text before it reaches the ledger.
 */
data class ExtractedTransaction(
    val rawMessageId: String,
    val kind: TxnKind,
    val amount: Money,
    val direction: Direction,
    val accountLast4: String?,
    val merchant: String?,
    val refNo: String?,
    val balance: Money?,
    /** Date stated in the message; `null` when the message has none and the received time is used. */
    val date: LocalDate?,
    val parsedBy: ParsedBy,
    /** 0..1. */
    val confidence: Float,
) {
    init {
        require(!amount.isNegative) { "amount is a magnitude; use direction for the sign" }
        require(confidence in 0f..1f) { "confidence must be in 0..1, was $confidence" }
    }
}

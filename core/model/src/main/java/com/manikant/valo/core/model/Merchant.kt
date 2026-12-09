package com.manikant.valo.core.model

/** A merchant or biller, after alias clean-up: "AMZN PAY*IN", "Amazon Pay" → one merchant. */
data class Merchant(val id: String, val displayName: String, val aliases: List<String>, val categoryId: String?)

/** A user correction turned into a rule: messages matching [matcher] get this category or kind. */
data class Rule(val id: String, val matcher: String, val categoryId: String?, val kind: TxnKind?)

/**
 * A regex template learned from a verified extraction, so later messages from the same sender
 * parse without the LLM.
 */
data class LearnedTemplate(
    val id: String,
    val senderHeader: String,
    val pattern: String,
    /** Regex group name → extraction field name. */
    val fieldMap: Map<String, String>,
    /** How many times the user or the validator confirmed its output. */
    val verifiedCount: Int,
)

package com.manikant.valo.core.model

/**
 * A merchant or biller, after alias clean-up: "AMZN PAY*IN", "Amazon Pay" → one merchant.
 * [billKind] says which kind of bill a biller sends ("electricity", "phone"), for billers whose
 * category is bills and utilities; null for everyone else and when a pack doesn't say.
 */
data class Merchant(
    val id: String,
    val displayName: String,
    val aliases: List<String>,
    val categoryId: String?,
    val billKind: String? = null,
)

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

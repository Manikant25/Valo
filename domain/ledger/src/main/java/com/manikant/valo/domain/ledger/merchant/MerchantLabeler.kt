package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Rule

/**
 * A merchant or payee that neither the user's rules nor the seed dictionary know, for the LLM to
 * suggest a category for: "QuickBasket? groceries", "Ravi Kumar, ₹24,000 on the 5th? rent".
 */
data class LabelRequest(
    /** [MerchantResolution.merchantId] of the unknown party: every printing of it shares this id. */
    val merchantId: String,
    val displayName: String,
    /** How sources printed it, as the model's evidence: names, descriptors, UPI IDs. */
    val printed: List<String>,
    /** A person paid by UPI or transfer rather than a business ("rent? family?"). */
    val isPerson: Boolean,
    /** Spends with this party in the ledger, and their total. */
    val count: Int,
    val total: Money,
    /** Days of the month the spends fell on, oldest first: a rent or a salary repeats on one. */
    val daysOfMonth: List<Int>,
)

/** What the model suggests. Never applied silently: the user confirms it, and it becomes a [Rule]. */
data class LabelSuggestion(
    val merchantId: String,
    val categoryId: String,
    /** A cleaner display name, when the model has one. */
    val displayName: String? = null,
    /** 0..1. */
    val confidence: Float,
) {
    init {
        require(categoryId in Categories.ALL) { "unknown category $categoryId" }
        require(confidence in 0f..1f) { "confidence must be in 0..1, was $confidence" }
    }

    /** The rule the user's confirmation creates; [request] supplies the printed name it matches. */
    fun toRule(request: LabelRequest): Rule = MerchantResolver.ruleFromCorrection(
        id = "label-${request.merchantId}",
        printed = request.printed.firstOrNull { '@' !in it } ?: request.printed.first(),
        categoryId = categoryId,
    )
}

/**
 * Labels unknown merchants and P2P payees with the on-device LLM (S4). The ledger only defines the
 * contract: the model reads the evidence and suggests; Kotlin never trusts a suggestion until the
 * user confirms it.
 */
fun interface MerchantLabeler {
    suspend fun label(requests: List<LabelRequest>): List<LabelSuggestion>
}

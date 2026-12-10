package com.manikant.valo.domain.ledger.merchant

/**
 * A [MerchantLabeler] that answers from a fixed function instead of a model, and remembers what
 * it was asked.
 */
class FakeMerchantLabeler(private val answer: (LabelRequest) -> LabelSuggestion?) : MerchantLabeler {

    val asked = mutableListOf<LabelRequest>()

    override suspend fun label(requests: List<LabelRequest>): List<LabelSuggestion> {
        asked += requests
        return requests.mapNotNull(answer)
    }
}

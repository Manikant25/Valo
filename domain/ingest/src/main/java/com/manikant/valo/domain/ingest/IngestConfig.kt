package com.manikant.valo.domain.ingest

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.domain.ingest.text.MessageCurrencies
import com.manikant.valo.domain.regions.ActiveRegions
import kotlinx.datetime.TimeZone

/**
 * Confidence levels and limits of the ingest pipeline. Confidence is kept in whole percent here
 * so thresholds compare exactly; [com.manikant.valo.core.model.ExtractedTransaction.confidence]
 * carries it as 0..1.
 */
data class IngestConfig(
    /**
     * The region packs the user has on: their formats, sender scheme and classifier rules. With
     * none, only the generic rules run and the rest goes to the model or to review.
     */
    val regions: ActiveRegions = ActiveRegions.NONE,
    /**
     * The user's home currency: what an amount printed without a currency marker is in. A marked
     * amount is in the currency it prints ([currencies]), whatever the home currency.
     */
    val homeCurrency: Currency,
    /**
     * The user's time zone, the device's on the phone: a message's arrival day supplies years
     * that dates don't print.
     */
    val zone: TimeZone,
    /** A built-in template: a reviewed, whole-message format. */
    val templateConfidencePercent: Int = 95,
    /** A template learned from a confirmed extraction. */
    val learnedConfidencePercent: Int = 90,
    /** The LLM extractor, after its answer passed the text checks. */
    val llmConfidencePercent: Int = 80,
    /**
     * The LLM extractor, when the running balance it read also follows from the previous message
     * for the account ([com.manikant.valo.domain.ingest.validation.BalanceCheck.CONFIRMED]): the
     * amount and the balance were then both checked against the account's history.
     */
    val llmBalanceConfirmedPercent: Int = 90,
    /** Below this, an extraction goes to the review queue instead of the ledger. */
    val reviewThresholdPercent: Int = 80,
    /**
     * Taken off when a running balance doesn't follow from its neighbours. Messages go missing
     * (cash, UPI Lite spends without an alert), so a break alone doesn't reject a template's
     * reading, but it sends a model's reading to review.
     */
    val balanceBreakPenaltyPercent: Int = 10,
    /** Verified same-sender examples given to the LLM extractor (PROJECT §8: 2–3). */
    val examplesPerSender: Int = 3,
) {
    init {
        val percents = listOf(
            templateConfidencePercent,
            learnedConfidencePercent,
            llmConfidencePercent,
            llmBalanceConfirmedPercent,
            reviewThresholdPercent,
            balanceBreakPenaltyPercent,
        )
        require(percents.all { it in 0..PERCENT }) { "confidence values are whole percent, 0..100" }
    }

    /** What a message's amounts are read in: the printed currency, else [homeCurrency]. */
    val currencies: MessageCurrencies = MessageCurrencies(homeCurrency, regions)

    internal companion object {
        const val PERCENT = 100

        fun fraction(percent: Int): Float = percent.toFloat() / PERCENT
    }
}

package com.manikant.valo.domain.ingest.validation

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.domain.ingest.IngestConfig
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.domain.ingest.text.AmountText
import com.manikant.valo.domain.ingest.text.DateText
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt

/**
 * The verdict on one reading.
 *
 * @property extraction the reading with its confidence lowered when the balance check broke.
 * @property reasons why it can't go to the ledger as it is; empty when it is [accepted].
 */
data class Validation(val extraction: ExtractedTransaction, val balance: BalanceCheck, val reasons: Set<ReviewReason>) {
    val accepted: Boolean get() = reasons.isEmpty()
}

/**
 * Checks a reading against its own message before the ledger sees it (PROJECT §8):
 * - **Printed, not invented.** The amount and the date must appear in the text, and so must any
 *   balance, account digits, merchant and reference the reading has. A value the text doesn't
 *   print is rejected, whoever read it.
 * - **Balances add up.** Where the message prints a balance, it must follow from the previous
 *   accepted message for the same account (previous balance − debit, or + credit), or lead to the
 *   next one. A break lowers the confidence by [IngestConfig.balanceBreakPenaltyPercent]: messages
 *   go missing, so a break alone isn't proof of a misread.
 * - **A repeat isn't a break.** The same alert posted again prints the same amount and balance
 *   ([BalanceCheck.REPEAT]): its confidence stays, and the ledger merges it with the first
 *   (#243 QA-68).
 * - **Confidence from the checks.** A model's reading whose balance is [BalanceCheck.CONFIRMED]
 *   rises to [IngestConfig.llmBalanceConfirmedPercent]: its amount and balance both agree with
 *   the account's history, which a guess rarely does.
 * - **Confident enough.** Below [IngestConfig.reviewThresholdPercent] the reading goes to review.
 *
 * Call [record] for every reading that reaches the ledger, so later messages are checked against it.
 */
class ExtractionValidator(private val config: IngestConfig) {

    private val chains = BalanceChains(config.regions)

    fun validate(message: RawMessage, extraction: ExtractedTransaction): Validation {
        val reasons = textProblems(message, extraction).toMutableSet()
        val balance = if (reasons.isEmpty()) chains.check(message, extraction) else BalanceCheck.UNCHECKED
        val percent = when {
            balance == BalanceCheck.BROKEN -> percentOf(extraction.confidence) - config.balanceBreakPenaltyPercent

            balance == BalanceCheck.CONFIRMED && extraction.parsedBy == ParsedBy.LLM ->
                maxOf(percentOf(extraction.confidence), config.llmBalanceConfirmedPercent)

            else -> percentOf(extraction.confidence)
        }
        val adjusted = extraction.copy(confidence = IngestConfig.fraction(percent.coerceIn(0, IngestConfig.PERCENT)))
        if (percent < config.reviewThresholdPercent) {
            reasons += ReviewReason.LOW_CONFIDENCE
            if (balance == BalanceCheck.BROKEN) reasons += ReviewReason.BALANCE_DOES_NOT_ADD_UP
        }
        return Validation(adjusted, balance, reasons)
    }

    /** Remembers an accepted reading's running balance. */
    fun record(message: RawMessage, extraction: ExtractedTransaction) {
        chains.record(message, extraction)
    }

    private fun textProblems(message: RawMessage, extraction: ExtractedTransaction): Set<ReviewReason> = buildSet {
        val text = message.body
        val receivedOn = message.receivedAt.toLocalDateTime(config.zone).date
        if (!AmountText.contains(
                text,
                extraction.amount,
                config.regions.gluedAmountMarkers,
            )
        ) {
            add(ReviewReason.AMOUNT_NOT_IN_TEXT)
        }
        extraction.date?.let { if (!DateText.contains(text, it, receivedOn)) add(ReviewReason.DATE_NOT_IN_TEXT) }
        extraction.balance?.let {
            if (!AmountText.contains(text, it, config.regions.gluedAmountMarkers)) add(ReviewReason.BALANCE_NOT_IN_TEXT)
        }
        extraction.accountLast4?.let { if (!printedDigits(text, it)) add(ReviewReason.ACCOUNT_NOT_IN_TEXT) }
        extraction.merchant?.let { if (!printedText(text, it)) add(ReviewReason.MERCHANT_NOT_IN_TEXT) }
        extraction.refNo?.let { if (!printedText(text, it)) add(ReviewReason.REFERENCE_NOT_IN_TEXT) }
    }

    /** The four digits stand alone after a mask (`XX8744`, `ending 8744`), not inside a longer number. */
    private fun printedDigits(text: String, last4: String): Boolean =
        last4.all(Char::isDigit) && Regex("""(?<![0-9])${Regex.escape(last4)}(?![0-9])""").containsMatchIn(text)

    /** Printed as given, ignoring case and runs of whitespace (a notification's line breaks). */
    private fun printedText(text: String, value: String): Boolean =
        squeeze(text).contains(squeeze(value), ignoreCase = true)

    private fun squeeze(text: String): String = text.replace(WHITESPACE, " ").trim()

    private fun percentOf(confidence: Float): Int = (confidence * IngestConfig.PERCENT).roundToInt()

    private companion object {
        val WHITESPACE = Regex("""\s+""")
    }
}

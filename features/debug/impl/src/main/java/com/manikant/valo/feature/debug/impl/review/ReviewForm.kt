package com.manikant.valo.feature.debug.impl.review

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.review.ReviewItem
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** A field the user typed that can't be read. */
internal enum class FormError { AMOUNT, BALANCE, LAST4, DATE }

/**
 * The fields of a review item as the user edits them, as typed. [toExtraction] reads them with
 * the same integer money parser the templates use; nothing is guessed.
 */
internal data class ReviewForm(
    val itemId: String,
    val amount: String,
    val direction: Direction,
    val kind: TxnKind,
    val last4: String,
    val merchant: String,
    val reference: String,
    val balance: String,
    /** `yyyy-mm-dd`. */
    val date: String,
    /** Shown after a save that failed. */
    val shownError: FormError? = null,
) {
    /** The first field that can't be read, or `null` when all can. */
    fun error(): FormError? = when {
        parsedAmount() == null -> FormError.AMOUNT
        balance.isNotBlank() && parsedBalance() == null -> FormError.BALANCE
        last4.isNotBlank() && !LAST4.matches(last4.trim()) -> FormError.LAST4
        date.isNotBlank() && parsedDate() == null -> FormError.DATE
        else -> null
    }

    /** The user's reading, or `null` while [error] names a field. */
    fun toExtraction(): ExtractedTransaction? {
        val amount = parsedAmount()
        return if (error() != null || amount == null) {
            null
        } else {
            ExtractedTransaction(
                rawMessageId = itemId,
                kind = kind,
                amount = amount,
                direction = direction,
                accountLast4 = last4.trim().ifEmpty { null },
                merchant = merchant.trim().ifEmpty { null },
                refNo = reference.trim().ifEmpty { null },
                balance = parsedBalance(),
                date = parsedDate(),
                parsedBy = ParsedBy.USER,
                confidence = 1f,
            )
        }
    }

    private fun parsedAmount() = MoneyParser.parse(amount, Currency.INR)?.takeUnless { it.isNegative || it.isZero }

    private fun parsedBalance() = balance.trim().ifEmpty { null }?.let { MoneyParser.parse(it, Currency.INR) }

    private fun parsedDate(): LocalDate? = date.trim().ifEmpty { null }?.let(::parseDate)

    companion object {
        private val LAST4 = Regex("^[0-9]{4}$")

        /** The proposal's fields, or a blank debit dated the day the message arrived. */
        fun of(item: ReviewItem, zone: TimeZone = TimeZone.currentSystemDefault()): ReviewForm {
            val proposal = item.proposal
            val received = item.message.receivedAt.toLocalDateTime(zone).date
            return ReviewForm(
                itemId = item.id,
                amount = proposal?.amount?.let { "%d.%02d".format(it.minor / PAISE, it.minor % PAISE) }.orEmpty(),
                direction = proposal?.direction ?: Direction.DEBIT,
                kind = proposal?.kind ?: TxnKind.PURCHASE,
                last4 = proposal?.accountLast4.orEmpty(),
                merchant = proposal?.merchant.orEmpty(),
                reference = proposal?.refNo.orEmpty(),
                balance = proposal?.balance?.let { "%d.%02d".format(it.minor / PAISE, it.minor % PAISE) }.orEmpty(),
                date = (proposal?.date ?: received).toString(),
            )
        }

        private fun parseDate(text: String): LocalDate? = try {
            LocalDate.parse(text)
        } catch (_: IllegalArgumentException) {
            null
        }

        private const val PAISE = 100L
    }
}

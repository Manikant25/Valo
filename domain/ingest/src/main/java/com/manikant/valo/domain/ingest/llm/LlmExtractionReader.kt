package com.manikant.valo.domain.ingest.llm

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.text.AmountText
import com.manikant.valo.domain.ingest.text.DateText
import com.manikant.valo.domain.ingest.text.Optional
import kotlinx.datetime.LocalDate

/**
 * Turns the model's printed values into an [ExtractedTransaction]: amounts through [AmountText]
 * (integer only), the date through [DateText], the account through its digits. Nothing is
 * repaired or guessed: a value that doesn't read makes the whole answer [Result.Unreadable].
 */
object LlmExtractionReader {

    sealed interface Result {
        data class Read(val extraction: ExtractedTransaction) : Result

        /** The model says the message moved no money. */
        data object NotTransaction : Result

        data class Unreadable(val field: String) : Result
    }

    private val LAST4 = Regex("""^[0-9]{4}$""")
    private const val LAST4_LENGTH = 4

    fun read(
        message: RawMessage,
        answer: LlmExtraction,
        receivedOn: LocalDate,
        confidence: Float,
        currency: Currency = Currency.INR,
    ): Result {
        val direction = answer.direction
        val amount = answer.amount?.let { AmountText.parse(it, currency) }?.takeUnless { it.isZero }
        val balance = Optional.read(answer.balance) { AmountText.parse(it, currency) }
        val date = Optional.read(answer.date) { DateText.parse(it, receivedOn) }
        val last4 = Optional.read(answer.accountLast4) { printed ->
            printed.filter(Char::isDigit).takeLast(LAST4_LENGTH).takeIf { LAST4.matches(it) }
        }
        return when {
            !answer.isTxn -> Result.NotTransaction

            direction == null -> Result.Unreadable("direction")

            amount == null -> Result.Unreadable("amount")

            balance == null -> Result.Unreadable("balance")

            date == null -> Result.Unreadable("date")

            last4 == null -> Result.Unreadable("account_last4")

            else -> Result.Read(
                ExtractedTransaction(
                    rawMessageId = message.id,
                    kind = answer.kind ?: if (direction == Direction.DEBIT) TxnKind.PURCHASE else TxnKind.INCOME,
                    amount = amount,
                    direction = direction,
                    accountLast4 = last4.value,
                    merchant = answer.merchant?.trim()?.ifEmpty { null },
                    refNo = answer.refNo?.trim()?.ifEmpty { null },
                    balance = balance.value,
                    date = date.value,
                    parsedBy = ParsedBy.LLM,
                    confidence = confidence,
                ),
            )
        }
    }

    /**
     * [extraction] of [text] as the model would print it, for a few-shot example; `null` when the
     * amount, balance or date can't be found printed in the text.
     */
    fun printed(
        text: String,
        extraction: ExtractedTransaction,
        receivedOn: LocalDate,
        gluedMarkers: List<Regex>,
    ): LlmExtraction? {
        val tokens = AmountText.tokens(text, extraction.amount.currency, gluedMarkers)
        val amount = tokens.firstOrNull { it.money == extraction.amount }?.printed
        val balance = extraction.balance?.let { b -> tokens.lastOrNull { it.money == b }?.printed }
        val date = extraction.date?.let { d -> DateText.spans(text, receivedOn).firstOrNull { it.date == d }?.printed }
        val missing = (extraction.balance != null && balance == null) || (extraction.date != null && date == null)
        return if (amount == null || missing) {
            null
        } else {
            LlmExtraction(
                isTxn = true,
                kind = extraction.kind,
                amount = amount,
                direction = extraction.direction,
                accountLast4 = extraction.accountLast4,
                merchant = extraction.merchant,
                refNo = extraction.refNo,
                balance = balance,
                date = date,
            )
        }
    }
}

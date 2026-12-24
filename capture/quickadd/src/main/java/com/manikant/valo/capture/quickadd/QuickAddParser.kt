package com.manikant.valo.capture.quickadd

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.core.model.rawMessage
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import com.manikant.valo.capture.quickadd.QuickAddVocabulary as Words

/**
 * Reads a typed quick-add sentence ("Gave 500 to Raju for milk, cash", "paid 1,200 rent",
 * "got 2k from Amit", "Raju ko 300 diye") into a raw message and a draft transaction, with fixed
 * rules and no model. Voice input feeds the same parser with the text recognised on the phone.
 *
 * - **Amount:** one marked with ₹, Rs, INR or rupees wins; otherwise the first number. `5k` and
 *   `1.5 lakh` are understood. No amount (or only zero) means `null`: the sheet asks for one.
 * - **Direction:** from the verb (gave, paid, spent → debit; got, received → credit), or
 *   refund / ATM / salary words. Without any, it guesses a debit (most quick-adds are cash spends)
 *   and lowers the confidence.
 * - **Who and what:** "to X" / "X ko" / "at X" for a payee, "from X" / "X se" for a payer, "for Y"
 *   / "on Y" / "Y ke liye" for the purpose; leftover words become the purpose ("paid 1,200 rent").
 * - **When:** today, or yesterday if it says so.
 */
class QuickAddParser(private val currency: Currency = Currency.INR) {

    /** `null` when [text] has no positive amount. [now] and [timeZone] date the entry. */
    fun parse(text: String, now: Instant, timeZone: TimeZone): QuickAddEntry? {
        val typed = text.trim()
        val tokens = tokenize(typed)
        val candidates = amountCandidates(tokens, currency)
        val chosen = candidates.firstOrNull { it.markedAsMoney } ?: candidates.firstOrNull()
        return chosen?.let { amount ->
            val ambiguous = candidates.size > 1 && candidates.count { it.markedAsMoney } != 1
            Reading(tokens, amount.tokenIndices).entry(typed, amount, ambiguous, now, timeZone)
        }
    }

    private class Meaning(val kind: TxnKind, val direction: Direction, val certain: Boolean)

    /** One pass over the tokens; [used] tracks which ones have been given a meaning. */
    private class Reading(private val tokens: List<Token>, amountTokens: Set<Int>) {
        private val used = amountTokens.toMutableSet()
        private val lowerWords = tokens.filter { it.kind == TokenKind.WORD }.map { it.lower }

        /** Verbs in order. "liye" means "took", except in "ke liye" ("for"). */
        private val verbs = lowerWords.filterIndexed { i, word ->
            (word in Words.debitVerbs || word in Words.creditVerbs) &&
                !(word in Words.purposeVerbExceptions && lowerWords.getOrNull(i - 1) in Words.purposeBefore)
        }

        fun entry(
            typed: String,
            amount: AmountCandidate,
            ambiguousAmount: Boolean,
            now: Instant,
            timeZone: TimeZone,
        ): QuickAddEntry {
            val meaning = meaning()
            val counterparty = when (meaning.direction) {
                Direction.DEBIT -> phraseAfter(Words.payeeAfter) ?: phraseBefore(Words.payeeBefore)
                Direction.CREDIT -> phraseAfter(Words.payerAfter) ?: phraseBefore(Words.payerBefore)
            }
            val statedPurpose = phraseAfter(Words.purposeAfter) ?: phraseBefore(Words.purposeBefore)
            val today = now.toLocalDateTime(timeZone).date
            val date = if (lowerWords.any { it in Words.yesterday }) today.minus(1, DateTimeUnit.DAY) else today
            val message = rawMessage(SourceType.QUICK_ADD, SENDER, typed, now)
            val conflicting = verbs.any { it in Words.debitVerbs } && verbs.any { it in Words.creditVerbs }
            var confidence = if (meaning.certain) CONFIDENT else GUESSED_DIRECTION
            if (ambiguousAmount) confidence -= PENALTY
            if (conflicting) confidence -= PENALTY
            return QuickAddEntry(
                message = message,
                draft = ExtractedTransaction(
                    rawMessageId = message.id,
                    kind = meaning.kind,
                    amount = amount.amount,
                    direction = meaning.direction,
                    accountLast4 = null,
                    merchant = counterparty,
                    refNo = null,
                    balance = null,
                    date = date,
                    parsedBy = ParsedBy.USER,
                    confidence = confidence.coerceAtLeast(MIN_CONFIDENCE),
                ),
                counterparty = counterparty,
                purpose = statedPurpose ?: leftoverWords(),
                paidWith = Words.paymentMode(lowerWords),
            )
        }

        private fun meaning(): Meaning {
            val firstVerb = verbs.firstOrNull()
            return when {
                lowerWords.any { it in Words.refundWords } -> Meaning(TxnKind.REFUND, Direction.CREDIT, certain = true)

                lowerWords.any { it in Words.atmWords } ->
                    Meaning(TxnKind.ATM_WITHDRAWAL, Direction.DEBIT, certain = true)

                firstVerb in Words.creditVerbs -> Meaning(TxnKind.INCOME, Direction.CREDIT, certain = true)

                firstVerb != null -> Meaning(TxnKind.PURCHASE, Direction.DEBIT, certain = true)

                lowerWords.any { it in Words.incomeNouns } -> Meaning(TxnKind.INCOME, Direction.CREDIT, certain = true)

                else -> Meaning(TxnKind.PURCHASE, Direction.DEBIT, certain = false)
            }
        }

        /** Up to [MAX_PHRASE_WORDS] words after the first unused [markers] word: "to **Chai Corner**". */
        fun phraseAfter(markers: Set<String>): String? {
            val marker = firstUnused(markers) ?: return null
            val phrase = mutableListOf<Int>()
            var index = marker + 1
            while (index < tokens.size && phrase.size < MAX_PHRASE_WORDS && isPhraseWord(index)) {
                if (tokens[index].lower !in Words.fillers) phrase += index
                index++
            }
            return take(marker, phrase)
        }

        /** Up to [MAX_PHRASE_WORDS] words before the first unused [markers] word: "**Raju** ko". */
        fun phraseBefore(markers: Set<String>): String? {
            val marker = firstUnused(markers) ?: return null
            val phrase = mutableListOf<Int>()
            var index = marker - 1
            while (index >= 0 && phrase.size < MAX_PHRASE_WORDS && isNameWord(index)) {
                phrase.add(0, index)
                index--
            }
            return take(marker, phrase)
        }

        /** Words nothing else claimed, as a purpose: "paid 1,200 **rent**". */
        private fun leftoverWords(): String? = tokens.indices
            .filter { isNameWord(it) && tokens[it].lower !in Words.refundWords && tokens[it].lower !in Words.atmWords }
            .take(MAX_PHRASE_WORDS)
            .joinToString(" ") { tokens[it].text }
            .ifEmpty { null }

        private fun firstUnused(markers: Set<String>): Int? = tokens.indices.firstOrNull {
            it !in used && tokens[it].kind == TokenKind.WORD && tokens[it].lower in markers
        }

        /** An unclaimed word that can be part of a name or purpose (fillers allowed inside). */
        private fun isPhraseWord(index: Int): Boolean =
            index !in used && tokens[index].kind == TokenKind.WORD && tokens[index].lower !in Words.notInPhrases

        private fun isNameWord(index: Int): Boolean = isPhraseWord(index) && tokens[index].lower !in Words.fillers

        private fun take(marker: Int, phrase: List<Int>): String? {
            if (phrase.isEmpty()) return null
            used += marker
            used += phrase
            return phrase.joinToString(" ") { tokens[it].text }
        }
    }

    companion object {
        /** [com.manikant.valo.core.model.RawMessage.sender] of every quick-add message. */
        const val SENDER = "user"

        /** The confidence of a reading with a clear direction and one amount; anything lower asks to be checked. */
        const val CONFIDENT = 0.9f

        private const val MAX_PHRASE_WORDS = 4
        private const val GUESSED_DIRECTION = 0.6f
        private const val PENALTY = 0.2f
        private const val MIN_CONFIDENCE = 0.3f
    }
}

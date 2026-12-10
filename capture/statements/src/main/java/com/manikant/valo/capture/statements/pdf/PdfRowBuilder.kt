package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.capture.statements.StatementProblem
import com.manikant.valo.capture.statements.pdf.PdfTableLayout.ReferenceColumn
import com.manikant.valo.capture.statements.table.MarkedAmount
import com.manikant.valo.capture.statements.table.magnitude
import com.manikant.valo.capture.statements.table.reject
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.Direction
import kotlinx.datetime.LocalDate

/**
 * Collects one transaction row's text: the line with its date, the lines its narration wraps
 * onto, and the line with its amounts (the same line as the date, unless the renderer kept the
 * file's drawing order).
 */
internal class PdfRowBuilder(val number: Int, val page: Int, private val date: LocalDate, private val start: String) {
    private val wrapped = mutableListOf<String>()
    private var tail: AmountTail? = null

    val complete: Boolean get() = tail != null
    val wrappedLines: Int get() = wrapped.size

    fun wrap(text: String) {
        wrapped += text
    }

    fun finish(amounts: AmountTail) {
        tail = amounts
    }

    fun build(layout: PdfTableLayout, semantics: BalanceSemantics): PdfRow {
        val tail = tail ?: reject(StatementProblem.AmbiguousAmount(number))
        val (refNo, description) = referenceAndDescription(layout.reference, tail.before)
        val (amountTokens, balanceToken) = splitBalance(tail.amounts, layout.hasBalance)
        val (amount, explicit) = amount(amountTokens, layout.debitFirst, semantics)
        return PdfRow(
            number = number,
            date = date,
            description = description,
            refNo = refNo,
            amount = amount,
            explicit = explicit,
            balance = balanceToken?.heldBalance(semantics),
        )
    }

    /**
     * The reference is a single token at the narration's edge the header puts it on; it needs
     * digits, so a narration's last word isn't taken for one.
     */
    private fun referenceAndDescription(column: ReferenceColumn, beforeAmounts: String): Pair<String?, String> {
        val head = start.split(' ').filter { it.isNotEmpty() }
        val tailWords = beforeAmounts.split(' ').filter { it.isNotEmpty() }
        var ref: String? = null
        var words = head
        var after = tailWords
        when (column) {
            ReferenceColumn.NONE -> Unit

            ReferenceColumn.BEFORE_DESCRIPTION -> if (head.size >= 2 && isReference(head.first())) {
                ref = head.first()
                words = head.drop(1)
            }

            ReferenceColumn.AFTER_DESCRIPTION -> when {
                tailWords.isNotEmpty() && isReference(tailWords.last()) -> {
                    ref = tailWords.last()
                    after = tailWords.dropLast(1)
                }

                tailWords.isEmpty() && head.size >= 2 && isReference(head.last()) -> {
                    ref = head.last()
                    words = head.dropLast(1)
                }
            }
        }
        val lines = listOf(words.joinToString(" ")) + wrapped + listOf(after.joinToString(" "))
        return ref to lines.filter { it.isNotEmpty() }.reduceOrNull(::joinWrapped).orEmpty()
    }

    private fun splitBalance(
        amounts: List<MarkedAmount?>,
        hasBalance: Boolean?,
    ): Pair<List<MarkedAmount?>, MarkedAmount?> = when {
        hasBalance == false -> amounts to null
        hasBalance == true || amounts.size >= 2 -> amounts.dropLast(1) to amounts.last()
        else -> amounts to null
    }

    /** The amount and, when the text says it, the direction. */
    private fun amount(
        tokens: List<MarkedAmount?>,
        debitFirst: Boolean,
        semantics: BalanceSemantics,
    ): Pair<Money, Direction?> {
        val filled = tokens.withIndex().filter { (_, token) -> token != null && !token.amount.isZero }
        val chosen = when {
            filled.size == 1 -> filled.single()

            // An explicit zero amount is a line too, as in the CSV reader.
            filled.isEmpty() -> tokens.withIndex().firstOrNull { it.value != null }

            else -> null
        }
        val token = chosen?.value ?: reject(StatementProblem.AmbiguousAmount(number))
        val byColumn = if (tokens.size == 2) {
            if ((chosen.index == 0) == debitFirst) Direction.DEBIT else Direction.CREDIT
        } else {
            null
        }
        val bySign = when {
            !token.amount.isNegative -> null
            semantics == BalanceSemantics.OWED -> Direction.CREDIT
            else -> Direction.DEBIT
        }
        return magnitude(token.amount) to (token.marker ?: bySign ?: byColumn)
    }

    private companion object {
        val REFERENCE = Regex("[A-Za-z0-9-]{4,}")
        const val MIN_REFERENCE_DIGITS = 3

        fun isReference(word: String): Boolean =
            REFERENCE.matches(word) && word.count(Char::isDigit) >= MIN_REFERENCE_DIGITS

        /**
         * Joins a narration's wrapped lines. Renderers break long words (UPI handles, NEFT
         * strings) after `/`, `@`, `-` or `_`, so no space goes back there; elsewhere the break
         * was a space.
         */
        fun joinWrapped(text: String, next: String): String {
            val lastWord = text.substringAfterLast(' ')
            return if (lastWord.length > 1 && lastWord.last() in JOINERS) text + next else "$text $next"
        }

        const val JOINERS = "/@-_"
    }
}

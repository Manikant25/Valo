package com.manikant.valo.domain.ingest.learned

import com.manikant.valo.core.model.ExtractedTransaction
import com.manikant.valo.domain.ingest.learned.LearnedTemplates.Field
import com.manikant.valo.domain.ingest.text.AmountText
import com.manikant.valo.domain.ingest.text.DateText
import kotlinx.datetime.LocalDate

/** Where one verified value is printed, and the group that replaces it in a learned template. */
internal data class Slot(val field: String, val group: String, val regex: String, val range: IntRange)

/**
 * Finds where each verified value is printed in a message. Long, specific values go first
 * (merchant, reference, date) so short ones (an amount, four digits) can't land inside them; each
 * value takes the first free place it fits, except the balance, which takes the last (alerts
 * print the amount before the balance).
 */
internal class SlotFinder(
    private val text: String,
    private val receivedOn: LocalDate,
    private val gluedMarkers: List<Regex>,
) {

    private val taken = mutableListOf<IntRange>()

    /** Slots in text order, or `null` when a verified value isn't printed in the text. */
    fun find(verified: ExtractedTransaction): List<Slot>? {
        val wanted = listOf(
            Want(Field.MERCHANT, "merchant", MERCHANT, verified.merchant) { literalRanges(it, boundedBy = null) },
            Want(Field.REF, "ref", REF, verified.refNo) { literalRanges(it, boundedBy = ALPHANUMERIC) },
            Want(Field.DATE, "date", DATE, verified.date) { date ->
                DateText.spans(text, receivedOn).filter { it.date == date }.map { it.range }
            },
            Want(Field.AMOUNT, "amount", AMOUNT, verified.amount) { amount ->
                AmountText.tokens(text, amount.currency, gluedMarkers).filter { it.money == amount }.map { it.range }
            },
            Want(Field.BALANCE, "balance", AMOUNT, verified.balance, last = true) { balance ->
                AmountText.tokens(text, balance.currency, gluedMarkers).filter { it.money == balance }.map { it.range }
            },
            Want(Field.ACCOUNT, "account", ACCOUNT, verified.accountLast4) { literalRanges(it, boundedBy = DIGIT) },
        )
        val slots = mutableListOf<Slot>()
        for (want in wanted) {
            if (want.value == null) continue
            val free = want.ranges().filter { range -> taken.none { it.first <= range.last && range.first <= it.last } }
            val range = (if (want.last) free.lastOrNull() else free.firstOrNull()) ?: return null
            taken += range
            slots += Slot(want.field, want.group, want.regex, range)
        }
        return slots.sortedBy { it.range.first }
    }

    private class Want<T : Any>(
        val field: String,
        val group: String,
        val regex: String,
        val value: T?,
        val last: Boolean = false,
        private val locate: (T) -> List<IntRange>,
    ) {
        fun ranges(): List<IntRange> = value?.let(locate).orEmpty()
    }

    /** Every place [value] is printed, not glued to a neighbouring character of class [boundedBy]. */
    private fun literalRanges(value: String, boundedBy: Regex?): List<IntRange> {
        if (value.isBlank()) return emptyList()
        val ranges = mutableListOf<IntRange>()
        var from = text.indexOf(value)
        while (from >= 0) {
            val range = from until from + value.length
            val before = text.getOrNull(range.first - 1)?.toString().orEmpty()
            val after = text.getOrNull(range.last + 1)?.toString().orEmpty()
            if (boundedBy == null || !(boundedBy.matches(before) || boundedBy.matches(after))) ranges += range
            from = text.indexOf(value, from + 1)
        }
        return ranges
    }

    private companion object {
        val ALPHANUMERIC = Regex("[A-Za-z0-9]")
        val DIGIT = Regex("[0-9]")

        const val AMOUNT = """\d[\d,]*(?:\.\d{1,2})?"""
        const val ACCOUNT = """\d{4}"""
        const val REF = """[A-Za-z0-9]+"""
        const val MERCHANT = """[^\n]+?"""
        const val DATE = """[^\n]+?"""
    }
}

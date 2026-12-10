package com.manikant.valo.capture.statements.pdf

import com.manikant.valo.capture.statements.table.normalizeLabel

/**
 * What the table header says about the rows below it. Extracted text has no column positions, so
 * the header is the only hint where the reference is and whether the last amount is a balance.
 */
internal data class PdfTableLayout(
    /** The header's text lines, skipped wherever they repeat (every page, usually). */
    val headerLines: Set<String>,
    val reference: ReferenceColumn,
    /** 2 for separate debit and credit columns, else 1. */
    val amountColumns: Int,
    /** With two amount columns: whether debit comes first. */
    val debitFirst: Boolean,
    /** Whether rows end with a running balance; `null` when there is no header to say. */
    val hasBalance: Boolean?,
) {
    enum class ReferenceColumn { NONE, BEFORE_DESCRIPTION, AFTER_DESCRIPTION }

    /** The most amounts a row can end with. */
    val maxAmounts: Int get() = amountColumns + if (hasBalance == false) 0 else 1

    companion object {
        /** No header found: references stay in the narration; two or more amounts end in a balance. */
        val UNKNOWN = PdfTableLayout(emptySet(), ReferenceColumn.NONE, 2, debitFirst = true, hasBalance = null)

        /**
         * The first line, or pair of lines when it wraps, that names a date, a description and an
         * amount and holds no data ([isData]: a row or an amount).
         */
        fun find(lines: List<TextLine>, isData: (String) -> Boolean): PdfTableLayout = lines.indices.asSequence()
            .filterNot { isData(lines[it].text) }
            .firstNotNullOfOrNull { index ->
                val line = lines[index]
                val next = lines.getOrNull(index + 1)?.takeIf { it.page == line.page && !isData(it.text) }
                layout(listOf(line.text)) ?: next?.let { layout(listOf(line.text, it.text)) }
            } ?: UNKNOWN

        private fun layout(texts: List<String>): PdfTableLayout? {
            val words = normalizeLabel(texts.joinToString(" ")).split(" ")
            fun first(names: Set<String>) = words.indexOfFirst { it in names }.takeIf { it >= 0 }

            val description = first(DESCRIPTION_WORDS)
            val debit = first(DEBIT_WORDS)
            val credit = first(CREDIT_WORDS)
            val hasAmount = debit != null || credit != null || first(AMOUNT_WORDS) != null
            if (first(DATE_WORDS) == null || description == null || !hasAmount) return null
            val reference = first(REFERENCE_WORDS)
            return PdfTableLayout(
                headerLines = texts.toSet(),
                reference = when {
                    reference == null -> ReferenceColumn.NONE
                    reference < description -> ReferenceColumn.BEFORE_DESCRIPTION
                    else -> ReferenceColumn.AFTER_DESCRIPTION
                },
                amountColumns = if (debit != null && credit != null) 2 else 1,
                debitFirst = debit == null || credit == null || debit < credit,
                hasBalance = first(BALANCE_WORDS) != null,
            )
        }

        private val DATE_WORDS = setOf("date", "dt")
        private val DESCRIPTION_WORDS = setOf("narration", "description", "particulars", "details", "remarks")
        private val REFERENCE_WORDS = setOf("ref", "reference", "chq", "cheque", "utr", "refno")
        private val DEBIT_WORDS = setOf("withdrawal", "withdrawals", "debit", "debits", "dr")
        private val CREDIT_WORDS = setOf("deposit", "deposits", "credit", "credits", "cr")
        private val AMOUNT_WORDS = setOf("amount", "amt")
        private val BALANCE_WORDS = setOf("balance", "outstanding")
    }
}

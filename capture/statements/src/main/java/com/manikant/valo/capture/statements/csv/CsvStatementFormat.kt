package com.manikant.valo.capture.statements.csv

import com.manikant.valo.core.model.Direction

/**
 * Which CSV columns hold what. Column names are matched to the header row ignoring case,
 * punctuation and spacing, so `Withdrawal Amt.` matches `withdrawal amt`.
 *
 * Use [detect] to guess the mapping from common Indian bank header names; the import screen can
 * then let the user correct it.
 */
data class CsvStatementFormat(
    val date: String,
    val description: String,
    val amounts: AmountColumns,
    /** Cheque number, UPI RRN or other reference; optional. */
    val reference: String? = null,
    /** Running balance after each line; optional, but without it opening and closing balances must be given. */
    val balance: String? = null,
    val delimiter: Char = ',',
) {
    internal val requiredColumns: List<String>
        get() = listOfNotNull(date, description, reference, balance) + amounts.columns

    companion object {
        /**
         * Guesses the mapping from a header row, or `null` when it lacks a date, a description or
         * an amount. Separate debit and credit columns win over a single amount column.
         */
        fun detect(header: List<String>, delimiter: Char = ','): CsvStatementFormat? {
            val names = header.map(::normalizeColumn)

            fun find(candidates: List<String>): String? =
                candidates.firstNotNullOfOrNull { candidate -> header.getOrNull(names.indexOf(candidate)) }

            val date = find(DATE_NAMES)
            val description = find(DESCRIPTION_NAMES)
            val debit = find(DEBIT_NAMES)
            val credit = find(CREDIT_NAMES)
            val amount = find(AMOUNT_NAMES)
            val indicator = find(INDICATOR_NAMES)
            val amounts = when {
                debit != null && credit != null -> AmountColumns.DebitCredit(debit = debit, credit = credit)
                amount != null && indicator != null -> AmountColumns.WithIndicator(amount, indicator)
                amount != null -> AmountColumns.Signed(amount)
                else -> null
            }
            if (date == null || description == null || amounts == null) return null
            return CsvStatementFormat(
                date = date,
                description = description,
                amounts = amounts,
                reference = find(REFERENCE_NAMES),
                balance = find(BALANCE_NAMES),
                delimiter = delimiter,
            )
        }

        private val DATE_NAMES = listOf(
            "txn date",
            "transaction date",
            "tran date",
            "date",
            "posting date",
            "value date",
        )
        private val DESCRIPTION_NAMES = listOf(
            "narration",
            "description",
            "particulars",
            "transaction details",
            "details",
            "remarks",
        )
        private val DEBIT_NAMES = listOf(
            "withdrawal amt", "withdrawal amount", "withdrawal amount inr", "withdrawals", "withdrawal",
            "debit amount", "debit amt", "debit", "debits", "dr amount", "dr",
        )
        private val CREDIT_NAMES = listOf(
            "deposit amt", "deposit amount", "deposit amount inr", "deposits", "deposit",
            "credit amount", "credit amt", "credit", "credits", "cr amount", "cr",
        )
        private val AMOUNT_NAMES = listOf("amount", "transaction amount", "amount inr", "txn amount")
        private val INDICATOR_NAMES = listOf("dr cr", "cr dr", "debit credit", "type", "txn type", "transaction type")
        private val REFERENCE_NAMES = listOf(
            "chq ref no", "ref no", "reference no", "reference number", "reference", "ref no cheque no",
            "cheque no", "chq no", "utr", "utr no",
        )
        private val BALANCE_NAMES = listOf(
            "balance",
            "closing balance",
            "running balance",
            "available balance",
            "balance inr",
            "balance amt",
        )
    }
}

/** How a line's amount and direction are written. */
sealed interface AmountColumns {

    val columns: List<String>

    /** Separate columns; exactly one is filled on each line. */
    data class DebitCredit(val debit: String, val credit: String) : AmountColumns {
        override val columns get() = listOf(debit, credit)
    }

    /**
     * One signed column. Banks put debits negative ([negativeMeans] = DEBIT); card statements
     * often put payments negative and spends positive ([negativeMeans] = CREDIT). A `Dr`/`Cr`
     * marker in the cell (`1,200.00 Dr`) wins over the sign.
     */
    data class Signed(val amount: String, val negativeMeans: Direction = Direction.DEBIT) : AmountColumns {
        override val columns get() = listOf(amount)
    }

    /** An unsigned amount plus a column saying `Dr`/`Cr` (or Debit/Credit, Withdrawal/Deposit). */
    data class WithIndicator(val amount: String, val indicator: String) : AmountColumns {
        override val columns get() = listOf(amount, indicator)
    }
}

/** Lowercase, with punctuation and repeated spaces collapsed: `Chq./Ref.No.` → `chq ref no`. */
internal fun normalizeColumn(name: String): String = name.lowercase().replace(NON_ALPHANUMERIC, " ").trim()

private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")

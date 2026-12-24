package com.manikant.valo.core.common.feedback

/**
 * The number a "looks wrong" report is about, by internal id only: a transaction's id (a hash, see
 * `RawMessage.id`) or the name of a total shown on a screen plus its period (`home.spent@2026-12`).
 *
 * The id is limited to a short run of letters, digits and `._:@-` with at least one letter, so
 * free text (a merchant name, an amount with a currency sign or spaces) can't be passed in by
 * mistake. Totals are named from a
 * fixed vocabulary in code ([total]); never build one from an instrument, account or card id, which
 * can carry the last digits of a card.
 */
data class ReportSubject(val type: Type, val id: String) {

    init {
        // At least one letter: a bare number could be an amount.
        require(ID.matches(id) && id.any(Char::isLetter)) {
            "Not an internal id (letters, digits and ._:@- only, at most $MAX_ID_LENGTH, with a letter)"
        }
    }

    enum class Type(val code: String) {
        /** One transaction, by its ledger id. */
        TRANSACTION("transaction"),

        /** A total or other figure worked out from many transactions, by screen name and period. */
        TOTAL("total"),
        ;

        companion object {
            fun fromCode(code: String): Type? = entries.firstOrNull { it.code == code }
        }
    }

    companion object {
        const val MAX_ID_LENGTH = 96

        // {1,96}: MAX_ID_LENGTH, written out so the ICU regex check can read it.
        private val ID = Regex("[A-Za-z0-9._:@-]{1,96}")

        fun transaction(id: String) = ReportSubject(Type.TRANSACTION, id)

        /**
         * A total named [name] (a code constant such as `home.spent`) for [period] (e.g. `2026-12`),
         * or for no particular period.
         */
        fun total(name: String, period: String? = null) =
            ReportSubject(Type.TOTAL, if (period == null) name else "$name@$period")
    }
}

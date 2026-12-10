package com.manikant.valo.domain.ingest.learned

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind

/**
 * Which verified kinds a learned template may repeat: only those its fixed words state. One
 * format carries many kinds (a credit alert is income, a refund, or money from your own other
 * account), so a kind no word gives away becomes plain purchase or income, and the ledger's
 * KindClassifier settles it from structure.
 */
internal object KindWords {

    private fun words(pattern: String) = Regex("""(?<![a-z])(?:$pattern)""", RegexOption.IGNORE_CASE)

    private val CUES: Map<TxnKind, Regex> = mapOf(
        TxnKind.FAILED to words("""fail|declined|unsuccessful"""),
        TxnKind.REVERSAL to words("""revers"""),
        TxnKind.REFUND to words("""refund"""),
        TxnKind.INTEREST to words("""interest|int\.?\s*pd"""),
        TxnKind.EMI to words("""emi(?![a-z])"""),
        TxnKind.FEE to words("""charges?(?![a-z])|fees?(?![a-z])"""),
        TxnKind.ATM_WITHDRAWAL to words("""atm(?![a-z])|withdrawn|withdrawal"""),
        TxnKind.TOPUP to words("""added\s+to|top[\s-]?up|loaded"""),
    )

    fun kindFor(verified: TxnKind, direction: Direction, fixedText: String): TxnKind {
        val stated = CUES[verified]?.containsMatchIn(fixedText) == true
        return when {
            stated -> verified
            direction == Direction.DEBIT -> TxnKind.PURCHASE
            else -> TxnKind.INCOME
        }
    }
}

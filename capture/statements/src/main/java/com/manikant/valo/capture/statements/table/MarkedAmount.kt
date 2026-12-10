package com.manikant.valo.capture.statements.table

import com.manikant.valo.capture.statements.BalanceSemantics
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyParser
import com.manikant.valo.core.model.Direction

/** An amount as printed, with the `Dr`/`Cr` marker after it if there was one. */
internal data class MarkedAmount(val amount: Money, val marker: Direction?) {

    /**
     * This amount as a balance held. A marker is unambiguous whatever the semantics (`Dr` is
     * money owed to the issuer, `Cr` money in the user's favour); a plain number is read with
     * [semantics].
     */
    fun heldBalance(semantics: BalanceSemantics): Money = when (marker) {
        Direction.DEBIT -> -magnitude(amount)
        Direction.CREDIT -> magnitude(amount)
        null -> semantics.held(amount)
    }

    companion object {
        /** `1,200.00 Dr`, `1200.00Cr`, `450 (Cr)`, `-80.50`, `₹ 99`; `null` when it isn't an amount. */
        fun parse(text: String, currency: Currency): MarkedAmount? {
            val match = DIRECTION_MARKER.matchEntire(text.trim())
            val amountText = match?.groupValues?.get(1) ?: text
            val marker = match?.groupValues?.get(2)?.let(::indicator)
            return MoneyParser.parse(amountText, currency)?.let { MarkedAmount(it, marker) }
        }

        private val DIRECTION_MARKER = Regex("""^(.*?)[\s.]*\(?(dr|cr)\.?\)?$""", RegexOption.IGNORE_CASE)
    }
}

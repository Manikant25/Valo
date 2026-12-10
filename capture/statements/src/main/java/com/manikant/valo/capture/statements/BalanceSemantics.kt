package com.manikant.valo.capture.statements

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.InstrumentType

/**
 * What the balances printed on a statement mean.
 *
 * An imported [com.manikant.valo.core.model.Statement] always holds balances as money the user
 * **has** ([HELD]), so opening + credits − debits = closing for every instrument. Card and BNPL
 * statements print the amount **owed** instead (a spend raises it); their balances are negated on
 * import, so ₹50,291.13 owed becomes −₹50,291.13 held.
 *
 * The caller knows which kind of instrument the file belongs to. It can't be guessed from a PDF:
 * without column positions a debit on an owed balance looks exactly like a credit on a held one.
 */
enum class BalanceSemantics {
    /** Bank accounts: the balance is money in the account; a `Dr` balance is overdrawn. */
    HELD,

    /** Credit cards and BNPL: the balance is money owed; a `Cr` balance is money the issuer owes back. */
    OWED,
    ;

    /** A plain printed balance (no `Dr`/`Cr` marker) as money held. */
    internal fun held(printed: Money): Money = if (this == OWED) -printed else printed

    companion object {
        fun of(type: InstrumentType): BalanceSemantics = when (type) {
            InstrumentType.CREDIT_CARD, InstrumentType.BNPL -> OWED
            else -> HELD
        }
    }
}

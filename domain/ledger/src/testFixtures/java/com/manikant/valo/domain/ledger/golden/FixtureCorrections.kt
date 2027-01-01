package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Rule
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ledger.merchant.MerchantResolver

/** What a user would tell Valo about a persona's money that no message says. */
object FixtureCorrections {

    /** Kinds whose transactions name a merchant or payee. */
    val MERCHANT_KINDS = setOf(TxnKind.PURCHASE, TxnKind.EMI, TxnKind.REFUND, TxnKind.FAILED, TxnKind.REVERSAL)

    /**
     * One correction per merchant and payee, as if the user had set each one's category once: the
     * generator's merchants are fictional, so the seed dictionary knows none of them. The rule is
     * written from the display name and the category of the merchant's purchases (or its EMIs);
     * every other printing must find it through alias clean-up.
     */
    fun oneRulePerMerchant(fixture: PersonaFixture): List<Rule> = fixture.transactions
        .filter { it.merchantKey != null && it.category != null && it.kind in MERCHANT_KINDS }
        .groupBy { it.merchantKey!! }
        .map { (key, txns) ->
            val typical = txns.firstOrNull { it.kind == TxnKind.PURCHASE } ?: txns.first()
            MerchantResolver.ruleFromCorrection(key, typical.merchant!!, typical.category, aliases = INDIA_ALIASES)
        }

    /**
     * What an extractor that can't see the money map would say: internal transfers, bill
     * payments, top-ups and ATM withdrawals arrive as plain purchases and income, refunds as
     * income (a UPI refund to an account prints like any credit), and the ledger must recognise
     * them from structure alone. Money into or back from a fund arrives as a purchase or income too:
     * only its payee tells (#294).
     */
    fun blind(kind: TxnKind, direction: Direction): TxnKind = when {
        kind == TxnKind.REFUND -> TxnKind.INCOME
        kind == TxnKind.INVESTMENT && direction == Direction.DEBIT -> TxnKind.PURCHASE
        kind == TxnKind.INVESTMENT -> TxnKind.INCOME
        kind !in OWN_MOVES -> kind
        direction == Direction.DEBIT -> TxnKind.PURCHASE
        else -> TxnKind.INCOME
    }

    val OWN_MOVES =
        setOf(TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP, TxnKind.ATM_WITHDRAWAL)
}

package com.manikant.valo.domain.ledger.merchant

import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.TxnKind

/**
 * The v1 spending categories (PROJECT §7), as the ids stored in `Transaction.categoryId`. The
 * synthetic generator uses the same ids.
 */
object Categories {
    const val FOOD_DELIVERY = "food_delivery"
    const val GROCERIES = "groceries"
    const val DINING_OUT = "dining_out"
    const val TRANSPORT = "transport"
    const val FUEL = "fuel"
    const val SHOPPING = "shopping"
    const val BILLS_UTILITIES = "bills_utilities"
    const val RENT = "rent"
    const val EMI_LOANS = "emi_loans"
    const val SUBSCRIPTIONS = "subscriptions"
    const val HEALTH = "health"
    const val EDUCATION = "education"
    const val TRAVEL = "travel"
    const val ENTERTAINMENT = "entertainment"
    const val FAMILY_P2P = "family_p2p"
    const val CASH = "cash"
    const val FEES_INTEREST = "fees_interest"
    const val OTHER = "other"

    val ALL: List<String> = listOf(
        FOOD_DELIVERY, GROCERIES, DINING_OUT, TRANSPORT, FUEL, SHOPPING, BILLS_UTILITIES, RENT, EMI_LOANS,
        SUBSCRIPTIONS, HEALTH, EDUCATION, TRAVEL, ENTERTAINMENT, FAMILY_P2P, CASH, FEES_INTEREST, OTHER,
    )

    /**
     * The category a kind fixes whoever the merchant is: an EMI is a loan repayment even at a shop,
     * a fee or interest charge is a cost of money, and an ATM withdrawal is cash.
     */
    fun forKind(kind: TxnKind, direction: Direction): String? = when {
        kind == TxnKind.EMI -> EMI_LOANS
        kind == TxnKind.FEE -> FEES_INTEREST
        kind == TxnKind.INTEREST && direction == Direction.DEBIT -> FEES_INTEREST
        kind == TxnKind.ATM_WITHDRAWAL -> CASH
        else -> null
    }

    /**
     * Kinds that never get a spending category: income and moves between the user's own
     * instruments. Interest earned is income.
     */
    fun uncategorized(kind: TxnKind, direction: Direction): Boolean = kind in NO_CATEGORY ||
        (kind == TxnKind.INTEREST && direction == Direction.CREDIT)

    private val NO_CATEGORY =
        setOf(TxnKind.INCOME, TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP)
}

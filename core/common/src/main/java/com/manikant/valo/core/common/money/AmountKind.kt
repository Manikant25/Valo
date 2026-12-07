package com.manikant.valo.core.common.money

/**
 * How an amount is shown (APP_SPEC §10.8). For [Debit], [Credit] and [Transfer] the direction
 * comes from the kind, so the sign of the amount itself is ignored.
 */
enum class AmountKind {
    /** Money spent: "−₹450". Never shown in red: spending isn't an error. */
    Debit,

    /** Income and refunds: "+₹2,000". */
    Credit,

    /** Between the user's own accounts: "↔ ₹10,000", not counted as spending or income. */
    Transfer,

    /** Totals and balances: "₹46,800", or "−₹1,200" when negative. */
    Neutral,
}

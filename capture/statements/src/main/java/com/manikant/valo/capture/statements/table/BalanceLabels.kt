package com.manikant.valo.capture.statements.table

/** Names statements give their opening and closing balances, matched after [normalizeLabel]. */
internal object BalanceLabels {

    enum class Kind { OPENING, CLOSING }

    /** The kind of balance a whole cell or line names, or `null`. */
    fun kind(text: String): Kind? = when (normalizeLabel(text)) {
        in OPENING -> Kind.OPENING
        in CLOSING -> Kind.CLOSING
        else -> null
    }

    /** Opening labels, longest first so `balance brought forward` wins over `brought forward`. */
    val OPENING: List<String> = listOf(
        "opening balance",
        "opening bal",
        "balance brought forward",
        "balance b f",
        "brought forward",
        "previous balance",
        "previous statement balance",
        "b f",
    ).sortedByDescending { it.length }

    /** Closing labels. A card's total amount due is its closing balance; the minimum due is not. */
    val CLOSING: List<String> = listOf(
        "closing balance",
        "closing bal",
        "balance carried forward",
        "balance c f",
        "carried forward",
        "total amount due",
        "total dues",
        "c f",
    ).sortedByDescending { it.length }
}

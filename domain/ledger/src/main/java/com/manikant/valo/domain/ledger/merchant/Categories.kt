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
     * Each category's name in English as a sentence writes it ("spent on bills and utilities"). The
     * assistant's model reads names, never ids, so an answer can't show `bills_utilities` to the
     * user (#171). Lower case, as the ids were: capitalised names made the model list categories
     * instead of giving the total.
     */
    val NAMES: Map<String, String> = mapOf(
        FOOD_DELIVERY to "food delivery",
        GROCERIES to "groceries",
        DINING_OUT to "dining out",
        TRANSPORT to "transport",
        FUEL to "fuel",
        SHOPPING to "shopping",
        BILLS_UTILITIES to "bills and utilities",
        RENT to "rent",
        EMI_LOANS to "EMIs and loans",
        SUBSCRIPTIONS to "subscriptions",
        HEALTH to "health",
        EDUCATION to "education",
        TRAVEL to "travel",
        ENTERTAINMENT to "entertainment",
        FAMILY_P2P to "family and friends",
        CASH to "cash",
        FEES_INTEREST to "fees and interest",
        OTHER to "other",
    )

    /**
     * [id]'s English name. A user's own category ([isUser]) reads as its words ("vegetable
     * seller"); any other id that isn't a v1 category is returned as it is.
     */
    fun name(id: String): String = NAMES[id] ?: if (isUser(id)) id.replace('_', ' ') else id

    /**
     * A category the user made by tagging a payee ("Gym", "Vegetable seller"): lower-case words
     * joined by `_`, like the v1 ids, so every screen that tidies an unknown id shows its name.
     */
    fun isUser(id: String): Boolean = id !in ALL && id == id.lowercase() && USER_ID.matches(id)

    /** A v1 category or one of the user's ([isUser]). */
    fun isValid(id: String): Boolean = id in ALL || isUser(id)

    /**
     * The id for a category the user names: a v1 category when the name is one ("Groceries",
     * "eating out" is not: it becomes its own), else the name as a user id. `null` for a name
     * with no letters or digits.
     */
    fun idFor(name: String): String? {
        val words = name.lowercase().split(NOT_WORD).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val id = words.joinToString("_").take(MAX_USER_ID)
        val named = NAMES.entries.firstOrNull { it.value.equals(words.joinToString(" "), ignoreCase = true) }?.key
        return named ?: id.trimEnd('_')
    }

    private val USER_ID = Regex("""^[\p{L}\p{Nd}]+(_[\p{L}\p{Nd}]+)*$""")
    private val NOT_WORD = Regex("""[^\p{L}\p{Nd}]+""")
    private const val MAX_USER_ID = 40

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
        setOf(TxnKind.INCOME, TxnKind.INTERNAL_TRANSFER, TxnKind.CARD_BILL_PAYMENT, TxnKind.TOPUP, TxnKind.INVESTMENT)
}

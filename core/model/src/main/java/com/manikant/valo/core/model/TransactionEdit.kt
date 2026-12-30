package com.manikant.valo.core.model

import com.manikant.valo.core.common.money.Money
import kotlin.time.Instant

/**
 * What the user changed about one transaction, kept across rebuilds and restarts and laid over the
 * ledger whenever it is shown. A transaction Valo captured (a message, a statement line) keeps the
 * bank's amount, date and account: the user can rename its payee, note it, change its kind or
 * exclude it. One the user added by hand (quick add) can also change its [amount] and
 * [occurredAt], and be deleted. A captured one takes them only as a [correction]: the user said
 * the number looks wrong and gave what the bank really said. `null` leaves a field as captured.
 */
data class TransactionEdit(
    val transactionId: String,
    /** The payee's name as the user knows it ("Javed, milkman"). */
    val payee: String? = null,
    /** A note; blank clears the captured one. */
    val note: String? = null,
    /** "This is a transfer to my own account", "this is a refund". */
    val kind: TxnKind? = null,
    /** A hand-added transaction's amount, always positive, in its own currency. */
    val amount: Money? = null,
    /** A hand-added transaction's date and time. */
    val occurredAt: Instant? = null,
    val hidden: Hidden = Hidden.NONE,
    /** [amount] and [occurredAt] correct what Valo read from the bank ("This number looks wrong"). */
    val correction: Boolean = false,
) {
    init {
        require(amount == null || (!amount.isNegative && !amount.isZero)) { "amount must be positive" }
    }

    /** Whether the transaction is left out of the ledger, and how. */
    enum class Hidden {
        NONE,

        /** A captured transaction that isn't the user's or shouldn't count: restorable. */
        EXCLUDED,

        /** A hand-added transaction the user deleted. */
        DELETED,
    }
}

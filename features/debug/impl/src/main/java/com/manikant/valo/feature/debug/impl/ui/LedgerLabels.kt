package com.manikant.valo.feature.debug.impl.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.data.pipeline.Activity
import com.manikant.valo.core.data.pipeline.ActivityKind
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.model.LinkType
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.core.model.ParsedBy
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.TxnKind
import com.manikant.valo.domain.ingest.review.ReviewReason
import com.manikant.valo.feature.debug.impl.R

// Labels for the ledger's enums, exhaustive like the pipeline's.

@StringRes
internal fun Direction.label(): Int = when (this) {
    Direction.DEBIT -> R.string.debug_direction_debit
    Direction.CREDIT -> R.string.debug_direction_credit
}

@StringRes
internal fun TxnKind.label(): Int = when (this) {
    TxnKind.PURCHASE -> R.string.debug_kind_purchase
    TxnKind.INCOME -> R.string.debug_kind_income
    TxnKind.INTERNAL_TRANSFER -> R.string.debug_kind_transfer
    TxnKind.CARD_BILL_PAYMENT -> R.string.debug_kind_bill
    TxnKind.TOPUP -> R.string.debug_kind_topup
    TxnKind.INVESTMENT -> R.string.debug_kind_investment
    TxnKind.ATM_WITHDRAWAL -> R.string.debug_kind_atm
    TxnKind.REFUND -> R.string.debug_kind_refund
    TxnKind.REVERSAL -> R.string.debug_kind_reversal
    TxnKind.FEE -> R.string.debug_kind_fee
    TxnKind.INTEREST -> R.string.debug_kind_interest
    TxnKind.EMI -> R.string.debug_kind_emi
    TxnKind.FAILED -> R.string.debug_kind_failed
}

@StringRes
internal fun InstrumentType.label(): Int = when (this) {
    InstrumentType.BANK_ACCOUNT -> R.string.debug_type_account
    InstrumentType.DEBIT_CARD -> R.string.debug_type_debit_card
    InstrumentType.CREDIT_CARD -> R.string.debug_type_credit_card
    InstrumentType.UPI_HANDLE -> R.string.debug_type_upi
    InstrumentType.UPI_LITE -> R.string.debug_type_upi_lite
    InstrumentType.WALLET -> R.string.debug_type_wallet
    InstrumentType.BNPL -> R.string.debug_type_bnpl
    InstrumentType.CASH -> R.string.debug_type_cash
}

/** How a link reads from the transaction on screen: [outgoing] when the link starts there. */
@StringRes
internal fun LinkType.label(outgoing: Boolean): Int = when (this) {
    LinkType.TRANSFER_PAIR -> R.string.debug_link_transfer
    LinkType.REFUND_OF -> if (outgoing) R.string.debug_link_refund_of else R.string.debug_link_refunded_by
    LinkType.REVERSAL_OF -> if (outgoing) R.string.debug_link_reversal_of else R.string.debug_link_reversed_by
    LinkType.BILL_PAYMENT_FOR_CYCLE -> R.string.debug_link_bill
}

@StringRes
@Suppress("CyclomaticComplexMethod") // A flat mapping: one branch per reason.
internal fun ReviewReason.label(): Int = when (this) {
    ReviewReason.NO_PARSER -> R.string.debug_reason_no_parser
    ReviewReason.UNCLASSIFIED -> R.string.debug_reason_unclassified
    ReviewReason.EXTRACTOR_SAYS_NOT_TRANSACTION -> R.string.debug_reason_not_transaction
    ReviewReason.MODEL_NO_ANSWER -> R.string.debug_reason_model_no_answer
    ReviewReason.UNREADABLE_EXTRACTION -> R.string.debug_reason_unreadable
    ReviewReason.OUTCOME_CONFLICT -> R.string.debug_reason_outcome
    ReviewReason.AMOUNT_NOT_IN_TEXT -> R.string.debug_reason_amount
    ReviewReason.DATE_NOT_IN_TEXT -> R.string.debug_reason_date
    ReviewReason.BALANCE_NOT_IN_TEXT -> R.string.debug_reason_balance
    ReviewReason.ACCOUNT_NOT_IN_TEXT -> R.string.debug_reason_account
    ReviewReason.MERCHANT_NOT_IN_TEXT -> R.string.debug_reason_merchant
    ReviewReason.REFERENCE_NOT_IN_TEXT -> R.string.debug_reason_reference
    ReviewReason.BALANCE_DOES_NOT_ADD_UP -> R.string.debug_reason_chain
    ReviewReason.LOW_CONFIDENCE -> R.string.debug_reason_confidence
    ReviewReason.UNEXPECTED_SENDER -> R.string.debug_reason_unexpected_sender
}

/** `food_delivery` → `Food delivery`: category ids are English words already. */
internal fun categoryName(id: String?): String =
    id?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "Uncategorised"

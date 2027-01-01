package com.manikant.valo.feature.debug.impl.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import com.manikant.valo.core.common.money.AmountKind
import com.manikant.valo.core.data.pipeline.MessageOutcome
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Direction
import com.manikant.valo.core.model.Transaction
import com.manikant.valo.core.model.TxnKind

/** The tag colour of an outcome: what reached the ledger, what waits, what didn't count. */
@Composable
@ReadOnlyComposable
internal fun outcomeColor(outcome: MessageOutcome): Color = when (outcome) {
    MessageOutcome.ACCEPTED, MessageOutcome.CONFIRMED -> ValoTheme.colors.status.positiveContainer
    MessageOutcome.NEEDS_REVIEW -> ValoTheme.colors.status.cautionContainer
    MessageOutcome.NOTICE -> ValoTheme.colors.status.infoContainer
    MessageOutcome.DROPPED, MessageOutcome.DISMISSED, MessageOutcome.DUPLICATE -> ValoTheme.colors.surface.quiet
}

/** Moves between own instruments aren't counted (APP_SPEC §10.8); the rest are spending or money in. */
internal fun Transaction.amountKind(): AmountKind = when {
    kind in OWN_MOVES -> AmountKind.Transfer
    direction == Direction.CREDIT -> AmountKind.Credit
    else -> AmountKind.Debit
}

private val OWN_MOVES =
    setOf(
        TxnKind.INTERNAL_TRANSFER,
        TxnKind.CARD_BILL_PAYMENT,
        TxnKind.TOPUP,
        TxnKind.ATM_WITHDRAWAL,
        TxnKind.INVESTMENT,
    )

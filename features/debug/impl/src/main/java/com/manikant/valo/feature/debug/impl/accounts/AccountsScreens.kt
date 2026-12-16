package com.manikant.valo.feature.debug.impl.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.AmountLine
import com.manikant.valo.feature.debug.impl.ui.Check
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Field
import com.manikant.valo.feature.debug.impl.ui.Note
import com.manikant.valo.feature.debug.impl.ui.Section
import com.manikant.valo.feature.debug.impl.ui.amountKind
import com.manikant.valo.feature.debug.impl.ui.display
import com.manikant.valo.feature.debug.impl.ui.label

@Composable
internal fun AccountsScreen(
    state: AccountsUiState,
    onAccount: (String) -> Unit,
    onConfirmAndLabel: () -> Unit,
    onBack: () -> Unit,
) {
    DebugScaffold(stringResource(R.string.debug_hub_accounts), onBack) {
        item(key = "confirm-and-label") {
            ValoCard(Modifier.fillMaxWidth(), onClick = onConfirmAndLabel) {
                Text(stringResource(R.string.debug_accounts_confirm_title), style = ValoTheme.typography.titleMd)
                Note(stringResource(R.string.debug_accounts_confirm_body))
            }
        }
        if (state.rows.isEmpty()) item { Note(stringResource(R.string.debug_accounts_empty)) }
        items(state.rows, key = { it.instrument.id }) { row ->
            ValoCard(Modifier.fillMaxWidth(), onClick = { onAccount(row.instrument.id) }) {
                InstrumentFields(row.instrument, row.fundedBy)
                Field(stringResource(R.string.debug_accounts_transactions), row.transactions.toString())
                row.balance?.let {
                    val label = if (row.anchored) R.string.debug_accounts_balance else R.string.debug_accounts_net
                    AmountLine(stringResource(label), it)
                }
            }
        }
    }
}

@Composable
private fun InstrumentFields(instrument: Instrument, fundedBy: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(instrument.label, style = ValoTheme.typography.titleMd, modifier = Modifier.weight(1f))
        Check(instrument.confirmedByUser)
    }
    Field(stringResource(R.string.debug_accounts_type), stringResource(instrument.type.label()))
    Field(stringResource(R.string.debug_accounts_issuer), instrument.issuer)
    Field(stringResource(R.string.debug_field_last4), instrument.last4)
    Field(stringResource(R.string.debug_accounts_funded_by), fundedBy)
    if (!instrument.confirmedByUser) Note(stringResource(R.string.debug_accounts_unconfirmed))
    Note(instrument.id)
}

@Composable
internal fun AccountLedgerScreen(state: AccountLedgerUiState, onBack: () -> Unit) {
    val instrument = state.instrument
    DebugScaffold(instrument?.label ?: stringResource(R.string.debug_hub_accounts), onBack) {
        item {
            Section(stringResource(R.string.debug_accounts_ledger, state.lines.size)) {
                Note(
                    stringResource(
                        if (state.anchored) R.string.debug_accounts_anchored else R.string.debug_accounts_unanchored,
                    ),
                )
                if (state.printedMismatches > 0) {
                    Note(stringResource(R.string.debug_accounts_mismatches, state.printedMismatches))
                }
            }
        }
        items(state.lines, key = { it.transaction.id }) { line -> LedgerLineCard(line) }
    }
}

@Composable
private fun LedgerLineCard(line: LedgerLine) {
    val txn = line.transaction
    ValoCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
            Text(
                line.merchant ?: stringResource(txn.kind.label()),
                style = ValoTheme.typography.titleSm,
                modifier = Modifier.weight(1f),
            )
            AmountText(txn.amount, kind = txn.amountKind())
        }
        Note("${txn.occurredAt.display()} · ${stringResource(txn.kind.label())}")
        AmountLine(stringResource(R.string.debug_accounts_running), line.running, expected = line.printed)
    }
}

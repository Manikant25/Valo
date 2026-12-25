package com.manikant.valo.feature.accounts.impl

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoOutlinedButton
import com.manikant.valo.core.designsystem.component.ValoSheet
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.model.InstrumentType
import com.manikant.valo.core.ui.money.AmountText

/**
 * C-02/C-03 for one instrument: what the ledger saw on it, the editor (name, type, what it spends
 * from, statement and due days), a merge suggestion when another looks the same, the instruments
 * merged into it, and the actions to merge it or say it isn't the user's.
 */
@Composable
internal fun InstrumentDetail(item: InstrumentItem, state: AccountsUiState.Ready, actions: AccountsActions) {
    val instrument = item.instrument
    var merging by rememberSaveable(instrument.id) { mutableStateOf(false) }
    DetailColumn {
        // Each part rises in after the one before it.
        var rise = 0
        Header(instrument, Modifier.riseIn(rise++))
        state.mergeSuggestion(instrument.id)?.let { other ->
            Banner(
                message = stringResource(R.string.accounts_merge_suggestion, instrument.label, other.label),
                tone = StatusTone.Info,
                actionLabel = stringResource(R.string.accounts_merge_suggestion_action),
                onAction = { actions.onMerge(instrument.id, other.id) }.takeUnless { state.busy },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (state.restored) Banner(stringResource(R.string.accounts_restored_note), StatusTone.Info)
        Evidence(item, Modifier.riseIn(rise++))
        Editor(instrument, state, actions, Modifier.riseIn(rise++))
        if (item.mergedIn.isNotEmpty()) MergedIn(item.mergedIn, state.busy, actions)
        ValoCard(Modifier.fillMaxWidth().riseIn(rise++)) {
            ValoOutlinedButton(
                onClick = { merging = true },
                enabled = !state.busy && state.mergeOptions(instrument.id).isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.accounts_merge)) }
            ValoOutlinedButton(
                onClick = { actions.onNotMine(instrument.id) },
                enabled = !state.busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(NOT_MINE_TAG),
            ) { Text(stringResource(R.string.accounts_not_mine)) }
            Secondary(stringResource(R.string.accounts_not_mine_body))
        }
    }
    if (merging) {
        MergeSheet(
            options = state.mergeOptions(instrument.id),
            onPick = { into ->
                merging = false
                actions.onMerge(instrument.id, into)
            },
            onDismiss = { merging = false },
        )
    }
}

/** An instrument the user said isn't theirs, with the way back. */
@Composable
internal fun NotMineDetail(instrument: Instrument, actions: AccountsActions) {
    DetailColumn {
        // Each part rises in after the one before it.
        var rise = 0
        Text(
            text = tightBullets(instrument.label),
            style = ValoTheme.typography.headlineSm,
            modifier = Modifier.riseIn(rise++).semantics { heading() },
        )
        Secondary(typeLine(instrument, emptyList()), Modifier.riseIn(rise++))
        StatusPill(stringResource(R.string.accounts_status_not_mine), StatusTone.Info, Modifier.riseIn(rise++))
        Text(
            stringResource(R.string.accounts_not_mine_detail),
            style = ValoTheme.typography.bodyMd,
            modifier = Modifier.riseIn(rise++),
        )
        ValoButton(onClick = {
            actions.onRestore(instrument.id)
        }, modifier = Modifier.riseIn(rise++).testTag(ITS_MINE_TAG)) {
            Text(stringResource(R.string.accounts_its_mine))
        }
    }
}

@Composable
private fun DetailColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(LocalBarsPadding.current)
            .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg)
            .widthIn(max = MAX_DETAIL_WIDTH),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.lg),
    ) { content() }
}

@Composable
private fun Header(instrument: Instrument, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
        Text(
            text = tightBullets(instrument.label),
            style = ValoTheme.typography.headlineSm,
            modifier = Modifier.semantics { heading() },
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        ) {
            // "To confirm" cross-fades to "Confirmed" once the user confirms it.
            Crossfade(
                targetState = instrument.confirmedByUser,
                animationSpec = tween(ValoTheme.motion.mediumMillis),
                label = "confirmed",
            ) { confirmed ->
                if (confirmed) {
                    StatusPill(stringResource(R.string.accounts_status_confirmed), StatusTone.Positive)
                } else {
                    StatusPill(stringResource(R.string.accounts_status_to_confirm), StatusTone.Caution)
                }
            }
            instrument.issuer?.let { Secondary(it) }
        }
    }
}

/** How the ledger knows it: how many transactions, when, and from which sources. */
@Composable
private fun Evidence(item: InstrumentItem, modifier: Modifier = Modifier) {
    ValoCard(modifier.fillMaxWidth()) {
        Text(typeLine(item.instrument, item.currencies), style = ValoTheme.typography.titleSm)
        Secondary(pluralStringResource(R.plurals.accounts_transactions, item.transactions, item.transactions))
        if (item.firstSeen != null && item.lastSeen != null) {
            Secondary(
                stringResource(R.string.accounts_seen_between, shortDate(item.firstSeen), shortDate(item.lastSeen)),
            )
        }
        if (item.sources.isNotEmpty()) {
            val names = item.sources.sorted().map { stringResource(it.label()) }.distinct().joinToString(", ")
            Secondary(stringResource(R.string.accounts_seen_in, names))
        }
        item.fundedByLabel?.let { Secondary(stringResource(R.string.accounts_funded_by, it), tight = true) }
        item.balance?.let { balance ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Secondary(stringResource(R.string.accounts_last_balance), Modifier.weight(1f))
                AmountText(balance, style = ValoTheme.typography.amountSm)
            }
        }
    }
}

@Composable
private fun MergedIn(merged: List<Instrument>, busy: Boolean, actions: AccountsActions) {
    ValoCard(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.accounts_merged_in_title),
            style = ValoTheme.typography.titleSm,
            modifier = Modifier.semantics { heading() },
        )
        merged.forEach { other ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(other.label, style = ValoTheme.typography.bodyMd)
                    Secondary(typeLine(other, emptyList()))
                }
                TextButton(onClick = { actions.onRestore(other.id) }, enabled = !busy) {
                    Text(stringResource(R.string.accounts_separate))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MergeSheet(options: List<Instrument>, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ValoSheet(onDismissRequest = onDismiss, title = stringResource(R.string.accounts_merge_sheet_title)) {
        Secondary(stringResource(R.string.accounts_merge_sheet_body))
        options.forEach { option ->
            ValoCard(Modifier.fillMaxWidth(), onClick = { onPick(option.id) }, haptic = ValoHapticEvent.Tick) {
                Text(tightBullets(option.label), style = ValoTheme.typography.titleSm)
                Secondary(typeLine(option, emptyList()))
            }
        }
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.accounts_cancel)) }
    }
}

private val MAX_DETAIL_WIDTH = 640.dp

internal const val CONFIRM_TAG = "account-confirm"
internal const val LABEL_FIELD_TAG = "account-label"
internal const val NOT_MINE_TAG = "account-not-mine"
internal const val ITS_MINE_TAG = "account-its-mine"

@ValoPreviews
@Composable
private fun InstrumentDetailPreview() {
    val state = AccountsPreviewData.ready
    ValoPreviewTheme { InstrumentDetail(state.items.first(), state, AccountsActions()) }
}

@ValoPreviews
@Composable
private fun NotMineDetailPreview() {
    ValoPreviewTheme { NotMineDetail(AccountsPreviewData.ready.notMine.first(), AccountsActions()) }
}

package com.manikant.valo.feature.accounts.impl

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.em
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.designsystem.component.Banner
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.EmptyStateArt
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.SkeletonCard
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.firstTime
import com.manikant.valo.core.designsystem.motion.rememberRiseInOnce
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.motion.riseInIf
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.util.plus
import com.manikant.valo.core.model.Instrument
import com.manikant.valo.core.ui.adaptive.ValoListDetail
import com.manikant.valo.core.ui.money.AmountText

/** What the user can do on C-01. */
internal class AccountsActions(
    val onConfirm: (InstrumentEdit) -> Unit = {},
    val onMerge: (id: String, into: String) -> Unit = { _, _ -> },
    val onNotMine: (String) -> Unit = {},
    val onRestore: (String) -> Unit = {},
)

/**
 * C-01 Accounts and cards (APP_SPEC §8.5) with confirm-and-label (O-09, C-03): every account,
 * card, UPI ID, wallet, pay-later account and cash the ledger discovered, grouped, the ones not
 * confirmed yet first. Opening one shows how it was found and lets the user confirm it, rename it,
 * fix its type, say what it spends from, set statement and due days, merge it with another, or
 * say it isn't theirs. List and detail sit side by side from medium width (the Fold4's inner
 * screen). Amounts follow the privacy eye through `LocalPrivacyMode`.
 */
@Composable
internal fun AccountsScreen(state: AccountsUiState, actions: AccountsActions, modifier: Modifier = Modifier) {
    ValoListDetail(
        modifier = modifier.testTag(ACCOUNTS_TEST_TAG),
        list = { openDetail -> AccountsList(state, openDetail) },
        detail = { key ->
            val ready = state as? AccountsUiState.Ready
            val item = key?.let { ready?.item(it) }
            val notMine = key?.let { ready?.notMine(it) }
            when {
                ready != null && item != null -> InstrumentDetail(item, ready, actions)

                notMine != null -> NotMineDetail(notMine, actions)

                else -> EmptyState(
                    title = stringResource(R.string.accounts_detail_empty),
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(LocalBarsPadding.current),
                )
            }
        },
    )
}

@Composable
private fun AccountsList(state: AccountsUiState, openDetail: (String) -> Unit) {
    when (state) {
        AccountsUiState.Loading -> Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(LocalBarsPadding.current)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) { repeat(LOADING_CARDS) { SkeletonCard(Modifier.fillMaxWidth().riseIn(it)) } }

        AccountsUiState.Empty -> EmptyState(
            title = stringResource(R.string.accounts_empty_title),
            body = stringResource(R.string.accounts_empty_body),
            art = EmptyStateArt.ValoOnDisc,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(LocalBarsPadding.current)
                .testTag(ACCOUNTS_EMPTY_TAG),
        )

        is AccountsUiState.Ready -> ReadyList(state, openDetail)
    }
}

@Composable
private fun ReadyList(state: AccountsUiState.Ready, openDetail: (String) -> Unit) {
    // Banner, headings and rows rise in one after another when the list first shows, in list
    // order; a row that scrolls back into view later is simply there.
    val rises = rememberRiseInOnce()
    val order = remember(state) { state.listKeys() }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(ACCOUNTS_LIST_TAG),
        // Under the shell's glass bars, clear of them at rest (#211).
        contentPadding = LocalBarsPadding.current +
            PaddingValues(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        if (state.toConfirm > 0) {
            item(key = "banner") {
                val rise = Modifier.riseInIf(rises.firstTime("banner"), order.indexOf("banner"))
                Banner(
                    message = pluralStringResource(
                        R.plurals.accounts_to_confirm_banner,
                        state.toConfirm,
                        state.toConfirm,
                    ),
                    tone = StatusTone.Info,
                    modifier = Modifier.fillMaxWidth().then(rise),
                )
            }
        }
        state.groups.forEach { (group, items) ->
            item(key = "group-$group") {
                val key = "group-$group"
                GroupHeading(stringResource(group.label()), Modifier.riseInIf(rises.firstTime(key), order.indexOf(key)))
            }
            items(items, key = { it.instrument.id }) { item ->
                val key = item.instrument.id
                InstrumentRow(
                    item,
                    onClick = { openDetail(item.instrument.id) },
                    modifier = Modifier.riseInIf(rises.firstTime(key), order.indexOf(key)),
                )
            }
        }
        if (state.notMine.isNotEmpty()) {
            item(key = "group-not-mine") {
                val key = "group-not-mine"
                GroupHeading(
                    stringResource(R.string.accounts_group_not_mine),
                    Modifier.riseInIf(rises.firstTime(key), order.indexOf(key)),
                )
            }
            items(state.notMine, key = { "not-mine-${it.id}" }) { instrument ->
                val key = "not-mine-${instrument.id}"
                NotMineRow(
                    instrument,
                    onClick = { openDetail(instrument.id) },
                    modifier = Modifier.riseInIf(rises.firstTime(key), order.indexOf(key)),
                )
            }
        }
    }
}

@Composable
private fun GroupHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = ValoTheme.typography.labelLg,
        color = ValoTheme.colors.content.secondary,
        modifier = modifier
            .padding(top = ValoTheme.spacing.md)
            .semantics { heading() },
    )
}

@Composable
private fun InstrumentRow(item: InstrumentItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val instrument = item.instrument
    ValoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(rowTag(instrument.id)),
        onClick = onClick,
        haptic = ValoHapticEvent.Tick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
                Text(
                    text = tightBullets(instrument.label),
                    modifier = Modifier.padding(bottom = ValoTheme.spacing.xxs),
                    style = ValoTheme.typography.titleSm,
                )
                Secondary(typeLine(instrument, item.currencies))
                item.fundedByLabel?.let { Secondary(stringResource(R.string.accounts_funded_by, it), tight = true) }
                Secondary(pluralStringResource(R.plurals.accounts_transactions, item.transactions, item.transactions))
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
            ) {
                item.balance?.let { AmountText(it, style = ValoTheme.typography.amountSm) }
                if (!instrument.confirmedByUser) {
                    StatusPill(stringResource(R.string.accounts_status_to_confirm), StatusTone.Caution)
                }
            }
        }
    }
}

@Composable
private fun NotMineRow(instrument: Instrument, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(rowTag(instrument.id)),
        onClick = onClick,
        haptic = ValoHapticEvent.Tick,
    ) {
        Text(
            text = tightBullets(instrument.label),
            modifier = Modifier.padding(bottom = ValoTheme.spacing.xs),
            style = ValoTheme.typography.titleSm,
            color = ValoTheme.colors.content.secondary,
        )
        Secondary(typeLine(instrument, emptyList()))
    }
}

/** "Credit card · ending 1049 · EUR €". */
@Composable
internal fun typeLine(instrument: Instrument, currencies: List<Currency>): String = listOfNotNull(
    stringResource(instrument.type.label()),
    instrument.last4?.let { stringResource(R.string.accounts_ending, it) },
    currencies.takeIf { it.isNotEmpty() }?.joinToString(", ", transform = ::currencyLabel),
).joinToString(" · ")

/** The ISO code, with the symbol when it says more than the code ("EUR €", but "CHF"). */
internal fun currencyLabel(currency: Currency): String =
    if (currency.symbol == currency.code) currency.code else "${currency.code} ${currency.symbol}"

/**
 * A caption line. With [tight], runs of the bullets in a masked number ("••2235") sit closer, as
 * Figtree sets them wide; the text itself is unchanged.
 */
@Composable
internal fun Secondary(text: String, modifier: Modifier = Modifier, tight: Boolean = false) {
    Text(
        text = if (tight) tightBullets(text) else AnnotatedString(text),
        modifier = modifier,
        style = ValoTheme.typography.caption,
        color = ValoTheme.colors.content.secondary,
    )
}

/** Lets UI tests find the screen. */
const val ACCOUNTS_TEST_TAG = "accounts"
internal const val ACCOUNTS_EMPTY_TAG = "accounts-empty"
internal const val ACCOUNTS_LIST_TAG = "accounts-list"

internal fun rowTag(id: String) = "account-$id"

private const val LOADING_CARDS = 3

internal class AccountsPreviewStates : PreviewParameterProvider<AccountsUiState> {
    override val values = sequenceOf(AccountsUiState.Loading, AccountsUiState.Empty, AccountsPreviewData.ready)
}

@ValoPreviews
@Composable
private fun AccountsScreenPreview(@PreviewParameter(AccountsPreviewStates::class) state: AccountsUiState) {
    ValoPreviewTheme { AccountsScreen(state, AccountsActions()) }
}

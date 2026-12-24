package com.manikant.valo.feature.alerts.impl

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.StatusPill
import com.manikant.valo.core.designsystem.component.StatusTone
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.firstTime
import com.manikant.valo.core.designsystem.motion.rememberRiseInOnce
import com.manikant.valo.core.designsystem.motion.riseInIf
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.designsystem.util.plus
import com.manikant.valo.core.ui.money.AmountText
import com.manikant.valo.core.ui.money.LocalNumberingStyle
import com.manikant.valo.feature.alerts.impl.engine.Alert
import com.manikant.valo.feature.alerts.impl.engine.AlertKind
import com.manikant.valo.feature.alerts.impl.engine.ScamAlert
import org.koin.compose.viewmodel.koinViewModel

/** N-01 Alerts inbox (APP_SPEC §8.6) with its ViewModel. */
@Composable
internal fun AlertsRoute(
    onBack: () -> Unit,
    onOpenScam: (String) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: AlertsViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AlertsScreen(
        state = state,
        onBack = onBack,
        onFilter = viewModel::filter,
        onOpen = { alert ->
            viewModel.open(alert.id)
            if (alert is ScamAlert) onOpenScam(alert.id)
        },
        onDismiss = viewModel::dismiss,
        onMarkAllRead = viewModel::markAllRead,
        onOpenSettings = onOpenSettings,
    )
}

/**
 * N-01 Alerts inbox: every nudge (pace, dues, refunds, scams), newest first, with a filter by
 * kind. Opening a scam alert shows its full warning (N-02); the others are marked read. Amounts
 * follow privacy mode.
 */
@Composable
internal fun AlertsScreen(
    state: AlertsUiState,
    onBack: () -> Unit,
    onFilter: (AlertKind?) -> Unit,
    onOpen: (Alert) -> Unit,
    onDismiss: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoScaffold(
        title = stringResource(R.string.alerts_title),
        onBack = onBack,
        modifier = modifier.testTag(ALERTS_TEST_TAG),
        actions = {
            TextButton(onClick = onOpenSettings, modifier = Modifier.testTag(ALERTS_SETTINGS_TEST_TAG)) {
                Text(stringResource(R.string.alerts_settings))
            }
        },
    ) { padding ->
        val shown = state.shown
        when {
            shown == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            state.alerts.isNullOrEmpty() -> EmptyState(
                title = stringResource(R.string.alerts_empty_title),
                body = stringResource(R.string.alerts_empty_body),
                actionLabel = stringResource(R.string.alerts_settings).takeIf { !state.anyNotifications },
                onAction = onOpenSettings.takeIf { !state.anyNotifications },
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding),
            )

            else -> AlertList(state, shown, padding, onFilter, onOpen, onDismiss, onMarkAllRead)
        }
    }
}

@Composable
private fun AlertList(
    state: AlertsUiState,
    shown: List<InboxAlert>,
    padding: PaddingValues,
    onFilter: (AlertKind?) -> Unit,
    onOpen: (Alert) -> Unit,
    onDismiss: (String) -> Unit,
    onMarkAllRead: () -> Unit,
) {
    val wording = rememberWording()
    val haptics = LocalValoHaptics.current
    // Cards rise in one after another when the inbox opens (not again on scrolling back); a
    // dismissed card fades and the cards below close the gap.
    val rises = rememberRiseInOnce()
    val still = ValoTheme.motion.reduceMotion
    LazyColumn(
        // The bar's padding goes inside the list, so the cards scroll under the glass top bar.
        modifier = Modifier.fillMaxSize().testTag(ALERT_LIST_TEST_TAG),
        contentPadding = padding + PaddingValues(
            horizontal = ValoTheme.spacing.gutter,
            vertical = ValoTheme.spacing.md,
        ),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
    ) {
        item(key = "filters") {
            Filters(state.filter) { kind ->
                haptics.perform(ValoHapticEvent.Tick)
                onFilter(kind)
            }
        }
        if (state.hasUnread) {
            item(key = "read-all") {
                TextButton(
                    onClick = {
                        haptics.perform(ValoHapticEvent.Confirm)
                        onMarkAllRead()
                    },
                    modifier = if (still) Modifier else Modifier.animateItem(fadeInSpec = null),
                ) { Text(stringResource(R.string.alerts_mark_all_read)) }
            }
        }
        if (shown.isEmpty()) {
            item(key = "none") {
                Text(
                    stringResource(R.string.alerts_filtered_empty),
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.content.secondary,
                )
            }
        }
        itemsIndexed(shown, key = { _, item -> item.alert.id }) { index, item ->
            AlertCard(
                item,
                wording.words(item.alert),
                onOpen = { onOpen(item.alert) },
                onDismiss = {
                    haptics.perform(ValoHapticEvent.Tick)
                    onDismiss(item.alert.id)
                },
                modifier = Modifier
                    .then(if (still) Modifier else Modifier.animateItem(fadeInSpec = null))
                    .riseInIf(rises.firstTime(item.alert.id), index),
            )
        }
    }
}

@Composable
private fun Filters(selected: AlertKind?, onFilter: (AlertKind?) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onFilter(null) },
            label = { Text(stringResource(R.string.alerts_filter_all)) },
        )
        AlertKind.entries.forEach { kind ->
            FilterChip(
                selected = selected == kind,
                onClick = { onFilter(kind) },
                label = { Text(stringResource(kind.label)) },
            )
        }
    }
}

@Composable
private fun AlertCard(
    item: InboxAlert,
    words: AlertWords,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ValoCard(onClick = onOpen, modifier = modifier.fillMaxWidth().testTag(ALERT_ITEM_TEST_TAG)) {
        Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A scam's pill icon pulses gently; brick stays on scams only.
                StatusPill(
                    stringResource(item.alert.kind.label),
                    item.alert.kind.tone,
                    pulseIcon = item.alert.kind == AlertKind.SCAM,
                )
                if (!item.read) {
                    Text(
                        stringResource(R.string.alerts_unread),
                        style = ValoTheme.typography.labelSm,
                        color = ValoTheme.colors.accent.primary,
                    )
                }
            }
            Text(
                words.title,
                style = ValoTheme.typography.titleSm,
                fontWeight = if (item.read) FontWeight.Normal else FontWeight.Medium,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    words.detail,
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.content.secondary,
                    modifier = Modifier.weight(1f),
                )
                words.amount?.let { AmountText(it, style = ValoTheme.typography.amountSm) }
            }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.alerts_dismiss))
            }
        }
    }
}

/** The inbox's words, in the user's numbering; amounts in them only reach notifications. */
@Composable
private fun rememberWording(): AlertWording {
    val resources = LocalContext.current.resources
    val configuration = LocalConfiguration.current
    val numbering = LocalNumberingStyle.current
    return remember(resources, configuration, numbering) {
        AlertWording(resources) { amount: Money -> MoneyFormat.format(amount, numbering) }
    }
}

internal val AlertKind.label: Int
    get() = when (this) {
        AlertKind.PACE -> R.string.alerts_filter_pace
        AlertKind.DUE -> R.string.alerts_filter_dues
        AlertKind.REFUND -> R.string.alerts_filter_refunds
        AlertKind.SCAM -> R.string.alerts_filter_scams
    }

private val AlertKind.tone: StatusTone
    get() = when (this) {
        AlertKind.SCAM -> StatusTone.Critical
        AlertKind.DUE, AlertKind.PACE -> StatusTone.Caution
        AlertKind.REFUND -> StatusTone.Info
    }

/** Lets UI tests find the screen, its settings button and its alerts. */
const val ALERTS_TEST_TAG = "alerts"
internal const val ALERTS_SETTINGS_TEST_TAG = "alerts_settings"
internal const val ALERT_ITEM_TEST_TAG = "alert_item"
internal const val ALERT_LIST_TEST_TAG = "alert_list"

@ValoPreviews
@Composable
private fun AlertsScreenPreview() {
    ValoPreviewTheme {
        AlertsScreen(
            state = AlertsUiState(alerts = AlertsPreviewData.inbox),
            onBack = {},
            onFilter = {},
            onOpen = {},
            onDismiss = {},
            onMarkAllRead = {},
            onOpenSettings = {},
        )
    }
}

@ValoPreviews
@Composable
private fun AlertsScreenEmptyPreview() {
    ValoPreviewTheme {
        AlertsScreen(
            state = AlertsUiState(alerts = emptyList(), anyNotifications = false),
            onBack = {},
            onFilter = {},
            onOpen = {},
            onDismiss = {},
            onMarkAllRead = {},
            onOpenSettings = {},
        )
    }
}

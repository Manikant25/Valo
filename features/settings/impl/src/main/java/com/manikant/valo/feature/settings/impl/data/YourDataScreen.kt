package com.manikant.valo.feature.settings.impl.data

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.settings.impl.R

/**
 * T-07 Your data (APP_SPEC §8.9): moving, backing up, restoring, exporting and deleting, each one
 * a card. Move to a new phone (D-01) is listed but not built yet.
 */
@Composable
internal fun YourDataScreen(onBack: () -> Unit, actions: List<YourDataAction>, modifier: Modifier = Modifier) {
    ValoScaffold(
        title = stringResource(R.string.your_data_title),
        onBack = onBack,
        modifier = modifier.testTag(YOUR_DATA_TEST_TAG),
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = ValoTheme.spacing.gutter, vertical = ValoTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            Text(
                text = stringResource(R.string.your_data_intro),
                modifier = Modifier.riseIn(0),
                style = ValoTheme.typography.bodyMd,
                color = ValoTheme.colors.content.secondary,
            )
            actions.forEachIndexed { index, action -> ActionCard(action, Modifier.riseIn(index + 1)) }
        }
    }
}

@Composable
internal fun ActionCard(action: YourDataAction, modifier: Modifier = Modifier) {
    val enabled = action.onClick != null
    ValoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag(action.tag)
            .semantics { if (!enabled) disabled() },
        onClick = action.onClick,
        haptic = ValoHapticEvent.Tick,
    ) {
        Text(
            text = stringResource(action.title),
            style = ValoTheme.typography.titleSm,
            color = if (enabled) ValoTheme.colors.content.primary else ValoTheme.colors.content.secondary,
        )
        Spacer(Modifier.height(ValoTheme.spacing.xs))
        Text(
            text = stringResource(action.body),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.secondary,
        )
    }
}

/** Settings' entry into T-07: a card that opens the hub. */
@Composable
internal fun YourDataEntry(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    ValoCard(
        modifier = modifier.fillMaxWidth().testTag(YOUR_DATA_ENTRY_TEST_TAG),
        onClick = onOpen,
        haptic = ValoHapticEvent.Tick,
    ) {
        Text(
            text = stringResource(R.string.your_data_title),
            modifier = Modifier.semantics { heading() },
            style = ValoTheme.typography.titleMd,
        )
        Spacer(Modifier.height(ValoTheme.spacing.xs))
        Text(
            text = stringResource(R.string.your_data_entry_body),
            style = ValoTheme.typography.caption,
            color = ValoTheme.colors.content.secondary,
        )
    }
}

const val YOUR_DATA_TEST_TAG = "your_data"
const val YOUR_DATA_ENTRY_TEST_TAG = "your_data_entry"

@ValoPreviews
@Composable
private fun YourDataScreenPreview() {
    ValoPreviewTheme {
        YourDataScreen(
            onBack = {},
            actions = listOf(
                YourDataAction(R.string.your_data_move, R.string.your_data_move_body, "move", null),
                YourDataAction(R.string.your_data_backup, R.string.your_data_backup_body, "backup") {},
                YourDataAction(R.string.your_data_restore, R.string.your_data_restore_body, "restore") {},
            ),
        )
    }
}

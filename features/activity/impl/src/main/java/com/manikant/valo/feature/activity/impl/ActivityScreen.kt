package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import com.manikant.valo.core.designsystem.component.EmptyState
import com.manikant.valo.core.designsystem.component.EmptyStateArt
import com.manikant.valo.core.designsystem.component.LocalBarsPadding
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.motion.riseIn
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.core.ui.adaptive.ValoListDetail

/**
 * A-01 Activity (APP_SPEC §8.2), as a shell: what will be here, and no made-up data. The app shell
 * supplies the title and the navigation around it. Valo rests on its disc and the words, then
 * the quick-add button, rise in (#211).
 */
@Composable
internal fun ActivityScreen(modifier: Modifier = Modifier, onQuickAdd: () -> Unit = {}) {
    // Nothing to list yet, so nothing opens a detail: on a wide screen the detail pane says what
    // will appear there.
    ValoListDetail(
        // Tags as resource ids: the scroll Macrobenchmark finds the screen with UI Automator.
        modifier = modifier.semantics { testTagsAsResourceId = true }.testTag(ACTIVITY_TEST_TAG),
        list = {
            // Under the glass bars (#211), with A-04's button below the empty state.
            Column(Modifier.fillMaxSize().padding(LocalBarsPadding.current)) {
                EmptyState(
                    title = stringResource(R.string.activity_empty_title),
                    body = stringResource(R.string.activity_empty_body),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    art = EmptyStateArt.ValoOnDisc,
                )
                // A-04: a cash expense, typed or said, checked, then saved to the ledger.
                ValoButton(
                    onClick = onQuickAdd,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(ValoTheme.spacing.gutter)
                        .riseIn(index = 3)
                        .testTag(ACTIVITY_QUICK_ADD_TEST_TAG),
                ) { Text(stringResource(R.string.activity_quick_add)) }
            }
        },
        detail = {
            EmptyState(
                title = stringResource(R.string.activity_detail_empty),
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(LocalBarsPadding.current),
                art = EmptyStateArt.ValoOnDisc,
            )
        },
    )
}

/** Lets UI tests find the screen. */
const val ACTIVITY_TEST_TAG = "activity"
const val ACTIVITY_QUICK_ADD_TEST_TAG = "activity_quick_add"

@ValoPreviews
@Composable
private fun ActivityScreenPreview() {
    ValoPreviewTheme { ActivityScreen() }
}

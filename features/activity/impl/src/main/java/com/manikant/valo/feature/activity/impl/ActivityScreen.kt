package com.manikant.valo.feature.activity.impl

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.manikant.valo.core.ui.adaptive.LocalOpenDetail
import com.manikant.valo.core.ui.adaptive.ValoListDetail
import kotlinx.datetime.LocalDate

/**
 * A-01 Activity (APP_SPEC §8.2): every transaction in the ledger, grouped by day, newest first,
 * under a search field and filter chips, with A-04's quick-add button below. Until there is a
 * transaction, Valo rests on its disc with what will appear here. The app shell supplies the
 * title and the navigation around it.
 */
@Composable
internal fun ActivityScreen(
    state: ActivityUiState,
    today: LocalDate,
    modifier: Modifier = Modifier,
    query: String = state.filter.query,
    filterActions: ActivityFilterActions = ActivityFilterActions(),
    onTag: (transactionId: String, categoryId: String?, name: String?) -> Unit = { _, _, _ -> },
    onUntag: (transactionId: String) -> Unit = {},
    editActions: (ActivityRow) -> EditActions = { EditActions() },
    wrongActions: WrongActions = WrongActions(),
    /** A-02's content for a transaction id, read again whenever [state] changes. */
    detailOf: (String) -> TransactionDetail? = { null },
    onQuickAdd: () -> Unit = {},
    receiptImage: suspend (String) -> ByteArray? = { null },
    onOpenReceiptPhoto: (String) -> Unit = {},
) {
    var tagging by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var wrong by rememberSaveable { mutableStateOf<String?>(null) }
    // A row opens A-02: full width on a phone (Back returns), beside the list on a tablet or an unfolded Fold.
    ValoListDetail(
        // Tags as resource ids: the scroll Macrobenchmark finds the screen with UI Automator.
        modifier = modifier.semantics { testTagsAsResourceId = true }.testTag(ACTIVITY_TEST_TAG),
        list = { openDetail ->
            // Under the glass bars (#211), with A-04's button below the list.
            Column(Modifier.fillMaxSize().padding(LocalBarsPadding.current)) {
                if (!state.isEmpty) ActivityFilterBar(query, state, filterActions)
                ListBody(state, today, onRowClick = { openDetail(it.id) }, onTagClick = { tagging = it.id })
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
        detail = { key ->
            DetailSlot(
                detail = remember(state, key) { key?.let(detailOf) },
                actions = { id ->
                    DetailActions(
                        onEdit = { editing = id },
                        onTag = { tagging = id },
                        onLooksWrong = { wrong = id },
                        onRestore = { detailOf(id)?.row?.let { editActions(it).onRestore() } },
                        onOpen = LocalOpenDetail.current,
                        receiptImage = receiptImage,
                        onOpenReceiptPhoto = onOpenReceiptPhoto,
                    )
                },
            )
        },
    )
    Sheets(
        { id -> state.row(id) ?: detailOf(id)?.row },
        state.facets.userCategories,
        today,
        SheetIds(editing, wrong, tagging),
        SheetCallbacks(onTag, onUntag, editActions, wrongActions),
    ) { closed ->
        when (closed) {
            Sheet.EDIT -> editing = null

            Sheet.WRONG -> wrong = null

            Sheet.TAG -> tagging = null

            Sheet.OPEN_WRONG -> {
                wrong = editing
                editing = null
            }
        }
    }
}

/** A-02 for the open transaction, or, before one is chosen beside the list, what will appear there. */
@Composable
private fun DetailSlot(detail: TransactionDetail?, actions: @Composable (String) -> DetailActions) {
    if (detail == null) {
        EmptyState(
            title = stringResource(R.string.activity_detail_empty),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(LocalBarsPadding.current),
            art = EmptyStateArt.ValoOnDisc,
        )
    } else {
        TransactionDetailPane(detail = detail, actions = actions(detail.row.id))
    }
}

/** Which sheet closed, or that the edit sheet hands over to "This number looks wrong". */
private enum class Sheet { EDIT, WRONG, TAG, OPEN_WRONG }

/** The rows whose sheets are open. */
private data class SheetIds(val editing: String?, val wrong: String?, val tagging: String?)

private class SheetCallbacks(
    val onTag: (transactionId: String, categoryId: String?, name: String?) -> Unit,
    val onUntag: (transactionId: String) -> Unit,
    val editActions: (ActivityRow) -> EditActions,
    val wrongActions: WrongActions,
)

/** The open sheets: edit, "This number looks wrong" and tag. */
@Composable
private fun Sheets(
    rowOf: (String) -> ActivityRow?,
    userCategories: List<String>,
    today: LocalDate,
    ids: SheetIds,
    callbacks: SheetCallbacks,
    onClose: (Sheet) -> Unit,
) {
    // The row may leave the list while its sheet is open (a filter, a rebuild): then the sheet closes.
    ids.editing?.let(rowOf)?.let { row ->
        val actions = callbacks.editActions(row)
        EditSheet(
            row = row,
            today = today,
            actions = EditActions(
                onSave = actions.onSave,
                onRemove = actions.onRemove,
                onRestore = actions.onRestore,
                onLooksWrong = { onClose(Sheet.OPEN_WRONG) },
                onUndoCorrection = actions.onUndoCorrection,
            ),
            onDismiss = { onClose(Sheet.EDIT) },
        )
    }
    ids.wrong?.let(rowOf)?.let { row ->
        WrongNumberSheet(
            row = row,
            bankMessage = callbacks.wrongActions.bankMessage(row),
            today = today,
            onSave = { callbacks.wrongActions.onSave(row, it) },
            onDismiss = { onClose(Sheet.WRONG) },
        )
    }
    ids.tagging?.let(rowOf)?.let { row ->
        TagSheet(
            row = row,
            userCategories = userCategories,
            onTag = { categoryId, name -> callbacks.onTag(row.id, categoryId, name) },
            onDismiss = { onClose(Sheet.TAG) },
            onRemove = { callbacks.onUntag(row.id) },
        )
    }
}

/** The list, or why there is none: nothing matches, the ledger is still loading, or it is empty. */
@Composable
private fun ColumnScope.ListBody(
    state: ActivityUiState,
    today: LocalDate,
    onRowClick: (ActivityRow) -> Unit,
    onTagClick: (ActivityRow) -> Unit,
) {
    val fill = Modifier.weight(1f).fillMaxWidth()
    when {
        state.noMatches -> Message(R.string.activity_no_matches_title, R.string.activity_no_matches_body, fill)

        !state.isEmpty -> ActivityList(
            days = state.days,
            today = today,
            contentPadding = PaddingValues(bottom = ValoTheme.spacing.sm),
            modifier = fill,
            onRowClick = onRowClick,
            onTagClick = onTagClick,
        )

        // The stored ledger is still being read: no "No transactions yet" flash.
        !state.restored -> Spacer(fill)

        else -> Message(R.string.activity_empty_title, R.string.activity_empty_body, fill)
    }
}

@Composable
private fun Message(title: Int, body: Int, modifier: Modifier) {
    EmptyState(
        title = stringResource(title),
        body = stringResource(body),
        modifier = modifier.verticalScroll(rememberScrollState()),
        art = EmptyStateArt.ValoOnDisc,
    )
}

/** Lets UI tests find the screen. */
const val ACTIVITY_TEST_TAG = "activity"
const val ACTIVITY_QUICK_ADD_TEST_TAG = "activity_quick_add"

@ValoPreviews
@Composable
private fun ActivityScreenPreview() {
    ValoPreviewTheme { ActivityScreen(ActivityUiState(restored = true), today = ActivityPreviewData.today) }
}

@ValoPreviews
@Composable
private fun ActivityScreenFilteredPreview() {
    ValoPreviewTheme { ActivityScreen(ActivityPreviewData.filtered, today = ActivityPreviewData.today) }
}

@ValoPreviews
@Composable
private fun ActivityScreenListPreview() {
    ValoPreviewTheme { ActivityScreen(ActivityPreviewData.state, today = ActivityPreviewData.today) }
}

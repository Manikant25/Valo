package com.manikant.valo.feature.activity.impl

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.activity.api.ActivityRoute
import com.manikant.valo.feature.activity.api.QuickAddRoute
import com.manikant.valo.feature.activity.api.ReceiptScanRoute
import com.manikant.valo.feature.activity.impl.quickadd.QuickAddDestination
import com.manikant.valo.feature.activity.impl.receipt.ReceiptScanDestination
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Clock

/**
 * Adds Activity to the app's NavHost. It is one of the main sections: `:app` draws the top bar and
 * the bottom bar or rail around it, and switches to it with the section's saved state.
 */
fun NavGraphBuilder.activitySection(onQuickAdd: () -> Unit = {}, onOpenReceiptPhoto: (String) -> Unit = {}) {
    composable<ActivityRoute> { ActivityRouteContent(onQuickAdd, onOpenReceiptPhoto) }
}

@Composable
private fun ActivityRouteContent(onQuickAdd: () -> Unit, onOpenReceiptPhoto: (String) -> Unit) {
    val viewModel: ActivityViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    // Read again when the screen comes back, so "Today" moves on after midnight.
    val today = remember(state) { Clock.System.todayIn(TimeZone.currentSystemDefault()) }
    ActivityScreen(
        state = state,
        today = today,
        query = query,
        filterActions = remember(viewModel) {
            ActivityFilterActions(
                onQuery = viewModel::search,
                onFilter = viewModel::setFilter,
                onClear = viewModel::clear,
            )
        },
        onTag = viewModel::tag,
        onUntag = viewModel::untag,
        editActions = { row ->
            EditActions(
                onSave = { viewModel.edit(row, it) },
                onRemove = { viewModel.remove(row) },
                onRestore = { viewModel.restore(row) },
                onUndoCorrection = { viewModel.undoCorrection(row) },
            )
        },
        wrongActions = remember(viewModel) { WrongActions(viewModel::bankMessage, viewModel::looksWrong) },
        detailOf = viewModel::detail,
        onSetRate = viewModel::setRate,
        onQuickAdd = onQuickAdd,
        receiptImage = viewModel::receiptImage,
        onOpenReceiptPhoto = onOpenReceiptPhoto,
    )
}

/**
 * Adds quick add (text and voice), the A-04 entry: Activity's *Add an expense*, the *Add cash
 * expense* shortcut (W-02) and the developer screens open it. A checked entry is saved to the ledger.
 */
fun NavGraphBuilder.quickAddScreen(onBack: () -> Unit, onScanReceipt: () -> Unit = {}) {
    composable<QuickAddRoute> { QuickAddDestination(onBack = onBack, onScanReceipt = onScanReceipt) }
}

/**
 * Adds receipt scanning (#304, phase 2), opened from quick add: a photo read on the phone into a
 * draft the user edits and saves. [onSaved] leaves once the receipt is in the ledger.
 */
fun NavGraphBuilder.receiptScanScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    composable<ReceiptScanRoute> { ReceiptScanDestination(onBack = onBack, onSaved = onSaved) }
}

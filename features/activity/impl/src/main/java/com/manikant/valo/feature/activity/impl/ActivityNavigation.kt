package com.manikant.valo.feature.activity.impl

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.feature.activity.api.ActivityRoute
import com.manikant.valo.feature.activity.api.QuickAddRoute
import com.manikant.valo.feature.activity.api.ReceiptScanRoute
import com.manikant.valo.feature.activity.impl.quickadd.QuickAddDestination
import com.manikant.valo.feature.activity.impl.receipt.ReceiptScanDestination

/**
 * Adds Activity to the app's NavHost. It is one of the main sections: `:app` draws the top bar and
 * the bottom bar or rail around it, and switches to it with the section's saved state.
 */
fun NavGraphBuilder.activitySection(onQuickAdd: () -> Unit = {}) {
    composable<ActivityRoute> { ActivityScreen(onQuickAdd = onQuickAdd) }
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

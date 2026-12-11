package com.manikant.valo.core.ui.adaptive

import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch

/**
 * List-detail for Activity, Plan and Accounts (APP_SPEC §7: "On tablets and foldables, Activity,
 * Plan and Accounts use a list-detail layout").
 *
 * - **Compact width** (a phone, a folded foldable): one pane. Opening an item shows its detail
 *   full width; Back returns to the list.
 * - **Medium and expanded width** (a tablet, an unfolded foldable such as the Galaxy Z Fold4's
 *   inner screen): list and detail side by side. Two panes start at medium width, not only at
 *   expanded, because an unfolded foldable in portrait is medium and has room for both. A hinge
 *   that separates the screen keeps the panes off it.
 *
 * [list] receives `openDetail(key)`; [detail] receives the open item's key, or `null` before one
 * is chosen (shown only when both panes fit). Keys are strings, so the open item survives a fold,
 * an unfold and process death.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun ValoListDetail(
    list: @Composable (openDetail: (String) -> Unit) -> Unit,
    detail: @Composable (key: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val directive = calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth(currentWindowAdaptiveInfo())
    val navigator = rememberListDetailPaneScaffoldNavigator<String>(scaffoldDirective = directive)
    val scope = rememberCoroutineScope()
    NavigableListDetailPaneScaffold(
        navigator = navigator,
        listPane = {
            AnimatedPane {
                list { key -> scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, key) } }
            }
        },
        detailPane = {
            AnimatedPane { detail(navigator.currentDestination?.contentKey) }
        },
        modifier = modifier,
    )
}

package com.manikant.valo.feature.debug.impl.playground

import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.debug.impl.DebugRoutes
import com.manikant.valo.feature.debug.impl.R
import com.manikant.valo.feature.debug.impl.ui.DebugScaffold
import com.manikant.valo.feature.debug.impl.ui.Note
import org.koin.compose.viewmodel.koinViewModel

/** The playground's three tabs share one destination, so their ViewModels (and the model) go together. */
internal fun NavGraphBuilder.playgroundDestination(onBack: () -> Unit) {
    composable<DebugRoutes.Playground> {
        val model: ModelViewModel = koinViewModel()
        val chat: ChatViewModel = koinViewModel()
        val extract: ExtractViewModel = koinViewModel()
        PlaygroundScreen(model, chat, extract, onBack)
    }
}

private enum class PlaygroundTab(val label: Int) {
    Model(R.string.debug_pg_tab_model),
    Chat(R.string.debug_pg_tab_chat),
    Extract(R.string.debug_pg_tab_extract),
}

@Composable
private fun PlaygroundScreen(
    model: ModelViewModel,
    chat: ChatViewModel,
    extract: ExtractViewModel,
    onBack: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val modelState by model.uiState.collectAsStateWithLifecycle()
    val chatState by chat.uiState.collectAsStateWithLifecycle()
    val extractState by extract.uiState.collectAsStateWithLifecycle()
    DebugScaffold(stringResource(R.string.debug_pg_title), onBack) {
        item {
            PrimaryTabRow(selectedTabIndex = tab, containerColor = ValoTheme.colors.background.canvas) {
                PlaygroundTab.entries.forEachIndexed { index, entry ->
                    Tab(
                        selected = tab == index,
                        onClick = { tab = index },
                        text = { Text(stringResource(entry.label)) },
                    )
                }
            }
        }
        item { Note(stringResource(R.string.debug_pg_private)) }
        when (PlaygroundTab.entries[tab]) {
            PlaygroundTab.Model -> modelTab(modelState, model)
            PlaygroundTab.Chat -> chatTab(chatState, chat)
            PlaygroundTab.Extract -> extractTab(extractState, extract)
        }
    }
}

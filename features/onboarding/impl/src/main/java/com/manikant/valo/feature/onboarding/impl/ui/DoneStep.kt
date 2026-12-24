package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFound
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundUiState
import com.manikant.valo.feature.onboarding.impl.steps.MoneyFoundViewModel
import org.koin.compose.viewmodel.koinViewModel

/** O-14 You're set: the summary, then Home and the tour. */
@Composable
internal fun DoneStep(movingPhones: Boolean, onFinish: () -> Unit) {
    val viewModel: MoneyFoundViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    DoneContent(state = state, showBrain = !movingPhones, onFinish = onFinish)
}

@Composable
internal fun DoneContent(
    state: MoneyFoundUiState,
    showBrain: Boolean,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    StepLayout(
        title = stringResource(R.string.onboarding_done_title),
        primaryLabel = stringResource(R.string.onboarding_done_go),
        onPrimary = onFinish,
        modifier = modifier,
        hero = { ValoCharacter(mood = ValoMood.Happy, size = ValoCharacterSize.Hero) },
    ) {
        ValoCard {
            CounterRow(R.string.onboarding_import_accounts, state.found.accounts)
            CounterRow(R.string.onboarding_import_cards, state.found.cards)
            CounterRow(R.string.onboarding_done_transactions, state.found.transactions)
            if (showBrain) {
                // A gap between label and status, which takes the rest of the row and wraps there.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md)) {
                    Text(stringResource(R.string.onboarding_done_brain), style = ValoTheme.typography.bodyLg)
                    Text(
                        stringResource(brainStatus(state.brain)),
                        modifier = Modifier.weight(1f),
                        style = ValoTheme.typography.bodyMd,
                        color = ValoTheme.colors.content.secondary,
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

/** One line on where Valo's brain is. */
private fun brainStatus(model: ModelState?): Int = when (model) {
    is ModelState.Waiting, is ModelState.Downloading, ModelState.Verifying -> R.string.onboarding_done_brain_downloading
    ModelState.Ready -> R.string.onboarding_done_brain_ready
    is ModelState.Lite -> R.string.onboarding_done_brain_lite
    is ModelState.NotDownloaded, is ModelState.Failed, null -> R.string.onboarding_done_brain_later
}

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun DonePreview() {
    ValoPreviewTheme {
        DoneContent(
            state = MoneyFoundUiState(found = MoneyFound(transactions = 48, accounts = 2, cards = 1)),
            showBrain = true,
            onFinish = {},
        )
    }
}

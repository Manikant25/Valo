package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.datastore.ModelSetupChoice
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.BrainUiState
import com.manikant.valo.feature.onboarding.impl.steps.BrainViewModel
import org.koin.compose.viewmodel.koinViewModel

/**
 * O-05 Meet Valo's brain: three swipeable cards on how the offline AI works, then the download
 * choice. The copy says "Valo's brain", never "model". Only the choice is saved here; the model
 * downloader acts on it.
 */
@Composable
internal fun BrainStep(onDone: () -> Unit) {
    val viewModel: BrainViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    BrainContent(
        state = state,
        onWifiOnly = viewModel::setWifiOnly,
        onChoose = { viewModel.choose(it, onDone) },
    )
}

@Composable
internal fun BrainContent(
    state: BrainUiState,
    onWifiOnly: (Boolean) -> Unit,
    onChoose: (ModelSetupChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = if (state.capable) ModelSetupChoice.DownloadNow else ModelSetupChoice.UseLite
    StepLayout(
        title = stringResource(R.string.onboarding_brain_title),
        primaryLabel = stringResource(
            if (state.capable) R.string.onboarding_brain_download else R.string.onboarding_brain_use_lite,
        ),
        onPrimary = { onChoose(primary) },
        secondaryLabel = stringResource(
            if (state.capable) R.string.onboarding_brain_later else R.string.onboarding_brain_download_anyway,
        ),
        onSecondary = { onChoose(if (state.capable) ModelSetupChoice.Later else ModelSetupChoice.DownloadNow) },
        modifier = modifier,
    ) {
        BrainCards()
        Note(stringResource(R.string.onboarding_brain_tradeoffs))
        if (state.capable) {
            SwitchRow(
                title = stringResource(R.string.onboarding_brain_wifi_only),
                body = stringResource(R.string.onboarding_brain_size_note),
                checked = state.wifiOnly,
                onCheckedChange = onWifiOnly,
            )
            Note(stringResource(R.string.onboarding_brain_while))
        } else {
            ValoCard {
                SectionHeading(stringResource(R.string.onboarding_brain_lite_title))
                Text(stringResource(R.string.onboarding_brain_lite_body), style = ValoTheme.typography.bodyLg)
            }
        }
        Note(stringResource(R.string.onboarding_brain_licence))
        Note(stringResource(R.string.onboarding_brain_tip))
    }
}

@Composable
private fun BrainCards() {
    val pager = rememberPagerState { CARDS }
    HorizontalPager(state = pager, pageSpacing = ValoTheme.spacing.md) { page ->
        val position = stringResource(R.string.onboarding_brain_card_position, page + 1, CARDS)
        ValoCard(
            Modifier
                .fillMaxWidth()
                .heightIn(min = CARD_MIN_HEIGHT)
                .semantics { stateDescription = position },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                when (page) {
                    0 -> {
                        ValoCharacter(mood = ValoMood.Thinking, size = ValoCharacterSize.Companion)
                        SectionHeading(stringResource(R.string.onboarding_brain_card1_title))
                        Text(stringResource(R.string.onboarding_brain_card1_body), style = ValoTheme.typography.bodyLg)
                    }

                    1 -> {
                        SectionHeading(stringResource(R.string.onboarding_brain_card2_title))
                        Text(stringResource(R.string.onboarding_brain_card2_does), style = ValoTheme.typography.bodyLg)
                        Text(stringResource(R.string.onboarding_brain_card2_maths), style = ValoTheme.typography.bodyLg)
                        Text(stringResource(R.string.onboarding_brain_card2_never), style = ValoTheme.typography.bodyLg)
                    }

                    else -> {
                        SectionHeading(stringResource(R.string.onboarding_brain_card3_title))
                        Bullet(stringResource(R.string.onboarding_brain_private))
                        Bullet(stringResource(R.string.onboarding_brain_offline))
                        Bullet(stringResource(R.string.onboarding_brain_fast))
                        Bullet(stringResource(R.string.onboarding_brain_no_account))
                        Bullet(stringResource(R.string.onboarding_brain_available))
                    }
                }
                Note(position)
            }
        }
    }
}

private const val CARDS = 3
private val CARD_MIN_HEIGHT = 240.dp

@ValoPreviews
@Composable
private fun BrainCapablePreview() {
    ValoPreviewTheme { BrainContent(state = BrainUiState(capable = true), onWifiOnly = {}, onChoose = {}) }
}

@ValoPreviews
@Composable
private fun BrainLitePreview() {
    ValoPreviewTheme { BrainContent(state = BrainUiState(capable = false), onWifiOnly = {}, onChoose = {}) }
}

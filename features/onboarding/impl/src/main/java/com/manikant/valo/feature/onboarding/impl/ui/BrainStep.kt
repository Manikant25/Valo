package com.manikant.valo.feature.onboarding.impl.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.ai.modelstore.DeviceTier
import com.manikant.valo.ai.modelstore.ModelState
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.BrainChoice
import com.manikant.valo.feature.onboarding.impl.steps.BrainUiState
import com.manikant.valo.feature.onboarding.impl.steps.BrainViewModel
import org.koin.compose.viewmodel.koinViewModel

/**
 * O-05 Meet Valo's brain: three swipeable cards on how the offline AI works, then the download
 * choice, picked by the device check. The copy says "Valo's brain", never "model". "Download"
 * starts the store's background download, "Use Valo Lite" switches to lite mode, "Later" changes
 * nothing; Settings → Valo's brain (T-05) offers the same later.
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
    onChoose: (BrainChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    val capable = state.capable
    StepLayout(
        title = stringResource(R.string.onboarding_brain_title),
        primaryLabel = stringResource(
            if (capable) R.string.onboarding_brain_download else R.string.onboarding_brain_use_lite,
        ),
        onPrimary = { onChoose(if (capable) BrainChoice.Download else BrainChoice.UseLite) },
        primaryEnabled = state.tier != null,
        secondaryLabel = stringResource(R.string.onboarding_brain_later),
        onSecondary = { onChoose(BrainChoice.Later) },
        modifier = modifier,
    ) {
        BrainCards()
        Note(stringResource(R.string.onboarding_brain_tradeoffs))
        if (capable) {
            DownloadChoice(state, onWifiOnly)
        } else {
            ValoCard {
                SectionHeading(stringResource(R.string.onboarding_brain_lite_title))
                Text(stringResource(R.string.onboarding_brain_lite_body), style = ValoTheme.typography.bodyLg)
            }
        }
        if (state.licence.isNotEmpty()) Note(stringResource(R.string.onboarding_brain_licence, state.licence))
        Note(stringResource(R.string.onboarding_brain_settings))
        Note(stringResource(R.string.onboarding_brain_tip))
    }
}

/** The capable phone's choice: size, Wi-Fi only, a borderline-phone warning, and any download under way. */
@Composable
private fun DownloadChoice(state: BrainUiState, onWifiOnly: (Boolean) -> Unit) {
    val size = if (state.sizeBytes > 0) Formatter.formatShortFileSize(LocalContext.current, state.sizeBytes) else null
    SwitchRow(
        title = stringResource(R.string.onboarding_brain_wifi_only),
        body = size?.let { stringResource(R.string.onboarding_brain_size, it) },
        checked = state.wifiOnly,
        onCheckedChange = onWifiOnly,
    )
    if (state.tier == DeviceTier.Warn) Note(stringResource(R.string.onboarding_brain_warn))
    Note(stringResource(R.string.onboarding_brain_while))
    when (val model = state.model) {
        is ModelState.Downloading -> {
            Note(stringResource(R.string.onboarding_brain_downloading))
            LinearProgressIndicator(progress = { model.fraction }, modifier = Modifier.fillMaxWidth())
        }

        is ModelState.Waiting, ModelState.Verifying -> Note(stringResource(R.string.onboarding_brain_downloading))

        ModelState.Ready -> Note(stringResource(R.string.onboarding_brain_ready))

        else -> Unit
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
    ValoPreviewTheme {
        BrainContent(state = BrainUiState(tier = DeviceTier.Supported, licence = "Apache 2.0"), onWifiOnly = {
        }, onChoose = {})
    }
}

@ValoPreviews
@Composable
private fun BrainLitePreview() {
    ValoPreviewTheme {
        BrainContent(state = BrainUiState(tier = DeviceTier.Unsupported), onWifiOnly = {}, onChoose = {})
    }
}

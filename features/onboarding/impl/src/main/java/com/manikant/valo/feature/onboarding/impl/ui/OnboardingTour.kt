package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.character.ValoCharacter
import com.manikant.valo.core.designsystem.character.ValoCharacterSize
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.flow.TourStep
import com.manikant.valo.feature.onboarding.impl.flow.TourViewModel
import org.koin.compose.viewmodel.koinViewModel

/**
 * The 3-step tour after O-14 (Safe-to-spend → Owed → Ask Valo), as a hint card over the bottom of
 * Home. `:app` places it over the shell; it draws nothing once the tour is done or closed.
 */
@Composable
fun OnboardingTour(modifier: Modifier = Modifier) {
    val viewModel: TourViewModel = koinViewModel()
    val step by viewModel.step.collectAsStateWithLifecycle()
    val current = step ?: return
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        TourCard(step = current, onNext = viewModel::next, onClose = viewModel::close)
    }
}

@Composable
internal fun TourCard(step: TourStep, onNext: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val last = step.ordinal == TourStep.entries.lastIndex
    ValoCard(
        modifier
            .fillMaxWidth()
            .padding(ValoTheme.spacing.gutter)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ValoCharacter(mood = ValoMood.Speaking, size = ValoCharacterSize.Avatar)
            SectionHeading(stringResource(step.title))
        }
        Text(stringResource(step.body), style = ValoTheme.typography.bodyLg)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Note(stringResource(R.string.onboarding_tour_position, step.ordinal + 1, TourStep.entries.size))
            Row {
                if (!last) TextButton(onClick = onClose) { Text(stringResource(R.string.onboarding_skip)) }
                ValoButton(onClick = onNext) {
                    Text(stringResource(if (last) R.string.onboarding_tour_done else R.string.onboarding_tour_next))
                }
            }
        }
    }
}

private val TourStep.title: Int
    get() = when (this) {
        TourStep.SafeToSpend -> R.string.onboarding_tour_safe_title
        TourStep.Owed -> R.string.onboarding_tour_owed_title
        TourStep.AskValo -> R.string.onboarding_tour_ask_title
    }

private val TourStep.body: Int
    get() = when (this) {
        TourStep.SafeToSpend -> R.string.onboarding_tour_safe_body
        TourStep.Owed -> R.string.onboarding_tour_owed_body
        TourStep.AskValo -> R.string.onboarding_tour_ask_body
    }

@ValoPreviews
@Composable
private fun TourCardPreview() {
    ValoPreviewTheme { TourCard(step = TourStep.SafeToSpend, onNext = {}, onClose = {}) }
}

package com.manikant.valo.feature.settings.impl.rates

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.designsystem.component.ValoCard
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.settings.impl.R
import com.manikant.valo.feature.settings.impl.withTick
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import org.koin.compose.viewmodel.koinViewModel
import java.time.format.DateTimeFormatter

/** T-12's daily exchange rates, on its ViewModel. */
@Composable
internal fun DailyRatesEntry(modifier: Modifier = Modifier, viewModel: DailyRatesViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DailyRatesCard(state = state, onChange = viewModel::setOn, modifier = modifier)
}

/**
 * The switch for the daily exchange-rate file (APP_SPEC T-12), what it downloads and that nothing
 * about the user is sent, and the day of the latest rates. The whole row toggles.
 */
@Composable
internal fun DailyRatesCard(state: DailyRatesUiState, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    ValoCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(DAILY_RATES_TAG)
                .toggleable(value = state.on, role = Role.Switch, onValueChange = withTick(onChange)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.md),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm)) {
                Text(stringResource(R.string.daily_rates_title), style = ValoTheme.typography.titleMd)
                Text(
                    stringResource(R.string.daily_rates_body),
                    style = ValoTheme.typography.bodyMd,
                    color = ValoTheme.colors.content.secondary,
                )
                Text(
                    text = state.latestDay?.let { stringResource(R.string.daily_rates_latest, dayAndMonth(it)) }
                        ?: stringResource(R.string.daily_rates_none),
                    style = ValoTheme.typography.caption,
                    color = ValoTheme.colors.content.secondary,
                )
            }
            Switch(checked = state.on, onCheckedChange = null)
        }
    }
}

/** "24 Dec" in the user's language. */
@Composable
private fun dayAndMonth(date: LocalDate): String =
    DateTimeFormatter.ofPattern("d MMM", LocalConfiguration.current.locales[0]).format(date.toJavaLocalDate())

/** The switch row. */
internal const val DAILY_RATES_TAG = "settings_daily_rates"

@Suppress("MagicNumber") // Sample data.
@ValoPreviews
@Composable
private fun DailyRatesCardPreview() {
    ValoPreviewTheme {
        DailyRatesCard(DailyRatesUiState(on = true, latestDay = LocalDate(2026, 12, 24)), onChange = {})
    }
}

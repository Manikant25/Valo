package com.manikant.valo.feature.settings.impl.region

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.designsystem.component.ValoButton
import com.manikant.valo.core.designsystem.component.ValoScaffold
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.core.designsystem.theme.ValoTheme
import com.manikant.valo.feature.settings.impl.R
import com.manikant.valo.feature.settings.impl.data.Caption
import com.manikant.valo.feature.settings.impl.data.FormColumn
import com.manikant.valo.feature.settings.impl.data.restartApp
import org.koin.compose.viewmodel.koinViewModel
import java.util.Locale

@Composable
internal fun RegionSettingsScreenRoute(onBack: () -> Unit, viewModel: RegionSettingsViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state.restartNeeded) { if (state.restartNeeded) restartApp(context) }
    RegionSettingsScreen(
        state = state,
        onBack = onBack,
        actions = RegionSettingsActions(
            onToggleCountry = viewModel::toggleCountry,
            onSearch = viewModel::search,
            onPickCurrency = viewModel::pickCurrency,
            onPickNumbering = viewModel::pickNumbering,
            onSave = viewModel::save,
        ),
    )
}

/**
 * Settings → Region and currency (#243 QA-31): the same choices as onboarding O-01, so its "You
 * can change all of this later in Settings" holds. Saving restarts Valo; the screen says so first.
 */
@Composable
internal fun RegionSettingsScreen(
    state: RegionSettingsState,
    onBack: () -> Unit,
    actions: RegionSettingsActions,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val names = remember(state.all, locale) { state.all.associateWith { countryName(it, locale) } }
    ValoScaffold(
        title = stringResource(R.string.region_title),
        onBack = onBack,
        modifier = modifier.testTag(REGION_TEST_TAG),
    ) { padding ->
        FormColumn(Modifier.padding(padding)) {
            Countries(state, names, actions)
            Heading(stringResource(R.string.region_currency_heading))
            Caption(stringResource(R.string.region_currency_body))
            Chips(
                options = state.currencyChoices,
                selected = { it.code == state.currency?.code },
                label = { "${it.code} ${it.symbol}" },
                onClick = actions.onPickCurrency,
            )
            val currency = state.currency
            if (state.currencyChanged && currency != null) {
                Text(
                    stringResource(R.string.region_currency_change, currency.code),
                    style = ValoTheme.typography.bodyMd,
                    modifier = Modifier.testTag(REGION_CURRENCY_NOTE_TAG),
                )
            }
            Heading(stringResource(R.string.region_numbering_heading))
            Chips(
                options = NUMBERING,
                selected = { it == state.numbering },
                label = { stringResource(numberingLabel(it)) },
                onClick = actions.onPickNumbering,
            )
            Caption(stringResource(R.string.region_restart_note))
            ValoButton(
                onClick = actions.onSave,
                enabled = state.changed && state.chosen.isNotEmpty() && !state.restartNeeded,
                haptic = ValoHapticEvent.Confirm,
                modifier = Modifier.fillMaxWidth().testTag(REGION_SAVE_TAG),
            ) { Text(stringResource(R.string.region_save)) }
        }
    }
}

/** "Where do you bank?": the chosen and suggested countries, and a search for any other. */
@Composable
private fun Countries(state: RegionSettingsState, names: Map<String, String>, actions: RegionSettingsActions) {
    Heading(stringResource(R.string.region_countries_heading))
    Caption(stringResource(R.string.region_countries_body))
    val shown = (state.chosen + state.suggested).distinct()
    Column {
        shown.forEach { country ->
            CountryRow(names[country] ?: country, country in state.withPack, country in state.chosen) {
                actions.onToggleCountry(country)
            }
        }
    }
    OutlinedTextField(
        value = state.query,
        onValueChange = actions.onSearch,
        label = { Text(stringResource(R.string.region_search)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag(REGION_SEARCH_TAG),
    )
    val query = state.query.trim()
    if (query.isNotEmpty()) {
        val matches = state.all.filter { code ->
            code !in shown &&
                (names[code].orEmpty().contains(query, ignoreCase = true) || code.equals(query, ignoreCase = true))
        }.take(MAX_SEARCH_RESULTS)
        Column {
            matches.forEach { country ->
                CountryRow(names[country] ?: country, country in state.withPack, checked = false) {
                    actions.onToggleCountry(country)
                }
            }
        }
    }
}

@Composable
private fun CountryRow(name: String, hasPack: Boolean, checked: Boolean, onToggle: () -> Unit) {
    val haptics = LocalValoHaptics.current
    ListItem(
        headlineContent = { Text(name) },
        supportingContent = {
            Text(stringResource(if (hasPack) R.string.region_has_pack else R.string.region_no_pack))
        },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = {
            haptics.perform(ValoHapticEvent.Tick)
            onToggle()
        }),
    )
}

@Composable
private fun Heading(text: String) {
    Text(text, style = ValoTheme.typography.titleSm)
}

/** One chip per option, the [selected] one highlighted; a pick ticks. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(
    options: List<T>,
    selected: (T) -> Boolean,
    label: @Composable (T) -> String,
    onClick: (T) -> Unit,
) {
    val haptics = LocalValoHaptics.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ValoTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(ValoTheme.spacing.xs),
    ) {
        options.forEach { option ->
            FilterChip(
                selected = selected(option),
                onClick = {
                    haptics.perform(ValoHapticEvent.Tick)
                    onClick(option)
                },
                label = { Text(label(option)) },
            )
        }
    }
}

private fun numberingLabel(style: NumberingStyle?): Int = when (style) {
    null -> R.string.region_numbering_auto
    NumberingStyle.Indian -> R.string.region_numbering_indian
    NumberingStyle.International -> R.string.region_numbering_international
}

private fun countryName(code: String, locale: Locale): String =
    Locale.Builder().setRegion(code).build().getDisplayCountry(locale).ifBlank { code }

private val NUMBERING: List<NumberingStyle?> = listOf(null, NumberingStyle.Indian, NumberingStyle.International)
private const val MAX_SEARCH_RESULTS = 8

const val REGION_TEST_TAG = "region_settings"
const val REGION_SEARCH_TAG = "region_search"
const val REGION_SAVE_TAG = "region_save"
const val REGION_CURRENCY_NOTE_TAG = "region_currency_note"

@ValoPreviews
@Composable
private fun RegionSettingsPreview() {
    ValoPreviewTheme {
        RegionSettingsScreen(
            state = RegionSettingsState(
                loaded = true,
                suggested = listOf("GB"),
                chosen = listOf("GB", "IE"),
                all = listOf("GB", "IE", "FR"),
                currency = Currency.EUR,
                currencyChoices = listOf(Currency.GBP, Currency.EUR),
                saved = RegionSettingsState.Saved(chosen = listOf("GB"), currency = Currency.GBP),
            ),
            onBack = {},
            actions = RegionSettingsActions(),
        )
    }
}

package com.manikant.valo.feature.onboarding.impl.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.designsystem.character.ValoMood
import com.manikant.valo.core.designsystem.haptics.LocalValoHaptics
import com.manikant.valo.core.designsystem.haptics.ValoHapticEvent
import com.manikant.valo.core.designsystem.preview.ValoPreviewTheme
import com.manikant.valo.core.designsystem.preview.ValoPreviews
import com.manikant.valo.feature.onboarding.impl.R
import com.manikant.valo.feature.onboarding.impl.steps.RegionUiState
import com.manikant.valo.feature.onboarding.impl.steps.RegionViewModel
import org.koin.compose.viewmodel.koinViewModel
import java.util.Locale

/** O-01 Language and region. */
@Composable
internal fun RegionStep(onContinue: () -> Unit) {
    val viewModel: RegionViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    RegionContent(
        state = state,
        onToggleCountry = viewModel::toggleCountry,
        onSearch = viewModel::search,
        onPickCurrency = viewModel::pickCurrency,
        onContinue = {
            viewModel.save()
            onContinue()
        },
    )
}

@Composable
internal fun RegionContent(
    state: RegionUiState,
    onToggleCountry: (String) -> Unit,
    onSearch: (String) -> Unit,
    onPickCurrency: (Currency) -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val names = remember(state.all, locale) { state.all.associateWith { countryName(it, locale) } }
    StepLayout(
        title = stringResource(R.string.onboarding_language_title),
        primaryLabel = stringResource(R.string.onboarding_continue),
        onPrimary = onContinue,
        primaryEnabled = state.currency != null,
        modifier = modifier,
        hero = {
            SeatedValo(mood = ValoMood.Happy, contentDescription = stringResource(R.string.onboarding_valo_waving))
        },
    ) {
        SectionHeading(stringResource(R.string.onboarding_language_heading))
        // English only for now: the list grows with the app's translations.
        ChipChoices(
            options = listOf(stringResource(R.string.onboarding_language_english)),
            selected = { true },
            label = { it },
            onClick = {},
        )
        Note(stringResource(R.string.onboarding_language_note))

        Countries(state, names, onToggleCountry, onSearch)

        SectionHeading(stringResource(R.string.onboarding_currency_heading))
        Note(stringResource(R.string.onboarding_currency_body))
        ChipChoices(
            options = state.currencyChoices,
            selected = { it.code == state.currency?.code },
            label = { "${it.code} ${it.symbol}" },
            onClick = onPickCurrency,
        )
        Note(stringResource(R.string.onboarding_region_later))
    }
}

/** "Where do you bank?": the chosen and suggested countries, and a search for any other. */
@Composable
private fun Countries(
    state: RegionUiState,
    names: Map<String, String>,
    onToggleCountry: (String) -> Unit,
    onSearch: (String) -> Unit,
) {
    SectionHeading(stringResource(R.string.onboarding_region_heading))
    Note(stringResource(R.string.onboarding_region_body))
    val shown = (state.chosen + state.suggested).distinct()
    Column {
        shown.forEach { country ->
            CountryRow(
                name = names[country] ?: country,
                hasPack = country in state.withPack,
                checked = country in state.chosen,
                onToggle = { onToggleCountry(country) },
            )
        }
    }
    OutlinedTextField(
        value = state.query,
        onValueChange = onSearch,
        label = { Text(stringResource(R.string.onboarding_region_search)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.query.isNotBlank()) {
        val query = state.query.trim()
        val matches = state.all.filter { code ->
            val name = names[code].orEmpty()
            code !in shown && (name.contains(query, ignoreCase = true) || code.equals(query, ignoreCase = true))
        }.take(MAX_SEARCH_RESULTS)
        Column {
            matches.forEach { country ->
                CountryRow(
                    name = names[country] ?: country,
                    hasPack = country in state.withPack,
                    checked = false,
                    onToggle = { onToggleCountry(country) },
                )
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
            val line = if (hasPack) R.string.onboarding_region_has_pack else R.string.onboarding_region_no_pack
            Text(stringResource(line))
        },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = {
            haptics.perform(ValoHapticEvent.Tick)
            onToggle()
        }),
    )
}

private fun countryName(code: String, locale: Locale): String =
    Locale.Builder().setRegion(code).build().getDisplayCountry(locale).ifBlank { code }

private const val MAX_SEARCH_RESULTS = 8

@ValoPreviews
@Composable
private fun RegionPreview() {
    ValoPreviewTheme {
        RegionContent(
            state = RegionUiState(
                suggested = listOf("GB"),
                chosen = listOf("GB", "IE"),
                all = listOf("GB", "IE", "FR"),
                withPack = emptySet(),
                currency = Currency.GBP,
                currencyChoices = listOf(Currency.GBP, Currency.EUR),
            ),
            onToggleCountry = {},
            onSearch = {},
            onPickCurrency = {},
            onContinue = {},
        )
    }
}

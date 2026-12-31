package com.manikant.valo.feature.settings.impl.region

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** #243 QA-31: the screen says what a currency change does, and saves only a change. */
@RunWith(AndroidJUnit4::class)
class RegionSettingsScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val stored = RegionSettingsState(
        loaded = true,
        chosen = listOf("GB"),
        all = listOf("GB", "IE"),
        currency = Currency.GBP,
        currencyChoices = listOf(Currency.GBP, Currency.EUR),
        saved = RegionSettingsState.Saved(chosen = listOf("GB"), currency = Currency.GBP),
    )

    private fun show(state: RegionSettingsState) = compose.setContent {
        ValoTheme { RegionSettingsScreen(state = state, onBack = {}, actions = RegionSettingsActions()) }
    }

    @Test
    fun unchangedChoicesCantBeSavedAndSayNothingAboutConverting() {
        show(stored)
        compose.onNodeWithTag(REGION_SAVE_TAG).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag(REGION_CURRENCY_NOTE_TAG).assertDoesNotExist()
    }

    @Test
    fun aNewCurrencySaysPastTotalsAreConvertedAndCanBeSaved() {
        show(stored.copy(currency = Currency.EUR))
        compose.onNodeWithTag(REGION_CURRENCY_NOTE_TAG).performScrollTo()
        compose.onNodeWithTag(REGION_SAVE_TAG).performScrollTo().assertIsEnabled()
    }
}

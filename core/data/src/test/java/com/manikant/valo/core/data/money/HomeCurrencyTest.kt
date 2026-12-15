package com.manikant.valo.core.data.money

import com.manikant.valo.core.common.money.Currency
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class HomeCurrencyTest {

    @Test
    fun theRegionsCurrencyIsTheDefault() {
        mapOf(
            "en-IN" to "INR",
            "hi-IN" to "INR",
            "en-US" to "USD",
            "en-GB" to "GBP",
            "de-DE" to "EUR",
            "ja-JP" to "JPY",
            "ar-KW" to "KWD",
            "pt-BR" to "BRL",
            "sw-KE" to "KES",
        ).forEach { (tag, code) ->
            assertEquals(tag, Currency.of(code), HomeCurrencies.forLocale(Locale.forLanguageTag(tag)))
        }
    }

    @Test
    fun aLocaleWithoutARegionFallsBackInsteadOfAssumingRupees() {
        assertEquals(HomeCurrencies.FALLBACK, HomeCurrencies.forLocale(Locale.forLanguageTag("en")))
        assertEquals(Currency.USD, HomeCurrencies.FALLBACK)
    }

    @Test
    fun theLocaleSourceReadsTheDeviceLocaleEachTime() = runTest {
        var locale = Locale.forLanguageTag("en-IN")
        val source = LocaleHomeCurrency { locale }
        assertEquals(Currency.INR, source.homeCurrency())
        locale = Locale.forLanguageTag("fr-FR")
        assertEquals(Currency.EUR, source.homeCurrency())
    }
}

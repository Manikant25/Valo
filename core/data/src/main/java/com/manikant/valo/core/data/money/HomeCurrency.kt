package com.manikant.valo.core.data.money

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.datastore.AppPreferencesRepository
import kotlinx.coroutines.flow.first
import java.util.Locale

/**
 * The ledger's home currency: what every total, Safe-to-spend and budget is shown in. Amounts in
 * other currencies are converted into it (PROJECT §6). Read when the ledger is built, so a change
 * applies from the next rebuild or restart.
 */
fun interface HomeCurrencySource {
    suspend fun homeCurrency(): Currency
}

object HomeCurrencies {

    /**
     * Used when the region names no currency (a language-only locale such as "en"). Any choice
     * is a guess there; the user's setting replaces it.
     */
    val FALLBACK: Currency = Currency.USD

    /** The currency of an ISO 3166 country code ("in" → INR, "GB" → GBP), or null when unknown. */
    fun forCountry(country: String): Currency? {
        if (country.length != 2) return null
        val locale = Locale.Builder().setRegion(country.uppercase(Locale.ROOT)).build()
        val code = runCatching { java.util.Currency.getInstance(locale)?.currencyCode }.getOrNull()
        return code?.let(Currency::forCode)
    }

    /** The currency of [locale]'s region (en-IN → INR, de-DE → EUR, ja-JP → JPY), else [FALLBACK]. */
    fun forLocale(locale: Locale): Currency {
        val code = runCatching { java.util.Currency.getInstance(locale)?.currencyCode }.getOrNull()
        return code?.let(Currency::forCode) ?: FALLBACK
    }
}

/**
 * The countries the phone is in, most trusted first: the SIM's, then the mobile network's. Each is an
 * ISO 3166 code; blank or missing ones are left out. The display language says less: an Indian
 * user with an en-GB phone still banks in rupees.
 */
fun interface DeviceCountries {
    fun countries(): List<String>

    companion object {
        val NONE = DeviceCountries { emptyList() }
    }
}

/** The user's chosen home currency, else the SIM or network country's, else the display region's. */
internal class PreferencesHomeCurrency(
    private val preferences: AppPreferencesRepository,
    private val countries: DeviceCountries = DeviceCountries.NONE,
    private val locale: () -> Locale = Locale::getDefault,
) : HomeCurrencySource {
    override suspend fun homeCurrency(): Currency = preferences.preferences.first().homeCurrency
        ?: countries.countries().firstNotNullOfOrNull(HomeCurrencies::forCountry)
        ?: HomeCurrencies.forLocale(locale())
}

/** The device region's currency, read each time it is asked for. */
internal class LocaleHomeCurrency(private val locale: () -> Locale = Locale::getDefault) : HomeCurrencySource {
    override suspend fun homeCurrency(): Currency = HomeCurrencies.forLocale(locale())
}

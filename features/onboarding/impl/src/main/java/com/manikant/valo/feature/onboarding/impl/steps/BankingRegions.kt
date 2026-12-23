package com.manikant.valo.feature.onboarding.impl.steps

import android.app.ActivityManager
import android.content.Context
import android.telephony.TelephonyManager
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.money.HomeCurrencies
import com.manikant.valo.domain.regions.RegionPackRegistry
import com.manikant.valo.domain.regions.RegionSignals
import java.util.Locale

/**
 * Where the user may bank (O-01): the countries the phone suggests, which of them a bundled region
 * pack covers, and each country's currency. Every country can be chosen; a pack only means Valo
 * already knows the banks' messages there.
 */
internal interface BankingRegions {
    /** ISO 3166 codes from the SIM, the network and the locale, most trusted first, upper case. */
    fun suggestedCountries(): List<String>

    /** Every country, as ISO 3166 codes. */
    fun allCountries(): List<String>

    fun hasPack(country: String): Boolean

    /** Ids of the packs covering [countries]. */
    fun packsFor(countries: Collection<String>): Set<String>

    fun currencyFor(country: String): Currency?

    /** The currency used when no country is chosen: the display region's. */
    fun fallbackCurrency(): Currency
}

/** [BankingRegions] from the phone (no permission needed) and the bundled packs. */
internal class DeviceBankingRegions(context: Context, private val registry: RegionPackRegistry) : BankingRegions {

    private val telephony = context.applicationContext.getSystemService(TelephonyManager::class.java)

    override fun suggestedCountries(): List<String> {
        val signals = RegionSignals(
            simCountries = listOfNotNull(telephony?.simCountryIso?.takeIf { it.isNotBlank() }),
            networkCountry = telephony?.networkCountryIso?.takeIf { it.isNotBlank() },
            localeCountry = Locale.getDefault().country.takeIf { it.isNotBlank() },
        )
        return (signals.simCountries + listOfNotNull(signals.networkCountry, signals.localeCountry))
            .map { it.trim().uppercase(Locale.ROOT) }
            .filter { it.length == 2 }
            .distinct()
    }

    override fun allCountries(): List<String> = Locale.getISOCountries().toList()

    override fun hasPack(country: String): Boolean = registry.available.any {
        country.uppercase(Locale.ROOT) in
            it.countries
    }

    override fun packsFor(countries: Collection<String>): Set<String> {
        val upper = countries.map { it.uppercase(Locale.ROOT) }.toSet()
        return registry.available.filter { pack -> pack.countries.any { it in upper } }.mapTo(linkedSetOf()) { it.id }
    }

    override fun currencyFor(country: String): Currency? = HomeCurrencies.forCountry(country)

    override fun fallbackCurrency(): Currency = HomeCurrencies.forLocale(Locale.getDefault())
}

/**
 * Whether this phone has the memory for Valo's brain (O-05's download choice). A stand-in until the
 * model downloader's device gate (S6 #46) replaces it: total RAM of at least [MIN_TOTAL_BYTES].
 */
internal fun interface BrainDeviceCheck {
    fun hasRoomForBrain(): Boolean
}

internal class MemoryBrainDeviceCheck(private val context: Context) : BrainDeviceCheck {
    override fun hasRoomForBrain(): Boolean {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info) ?: return false
        return info.totalMem >= MIN_TOTAL_BYTES
    }

    private companion object {
        /** About 6 GB: the phone reports a little less than its nominal RAM. */
        const val MIN_TOTAL_BYTES = 5_500_000_000L
    }
}

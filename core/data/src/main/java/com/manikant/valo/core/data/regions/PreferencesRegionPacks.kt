package com.manikant.valo.core.data.regions

import android.content.Context
import android.telephony.TelephonyManager
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.regions.RegionPackRegistry
import com.manikant.valo.domain.regions.RegionSignals
import kotlinx.coroutines.flow.first
import java.util.Locale

/**
 * The packs the user chose (Settings → Regions and currency), else the ones the phone's
 * [RegionSignals] suggest (PROJECT §4, "Choosing packs"). Read when a session starts, so a change
 * applies from the next one.
 */
internal class PreferencesRegionPacks(
    private val preferences: AppPreferencesRepository,
    private val registry: RegionPackRegistry,
    private val signals: () -> RegionSignals,
) : RegionPackSource {
    override suspend fun activeRegions(): ActiveRegions =
        registry.active(preferences.preferences.first().regionPacks, signals())
}

/**
 * What the phone says about its country, with no permission: the SIM's and the network's
 * country (`TelephonyManager`) and the locale's region. Only the default SIM: reading the second
 * SIM's country needs the phone-state permission, which Valo doesn't ask for.
 */
internal class DeviceRegionSignals(context: Context, private val locale: () -> Locale = Locale::getDefault) :
    () -> RegionSignals {

    private val telephony = context.applicationContext.getSystemService(TelephonyManager::class.java)

    override fun invoke(): RegionSignals = RegionSignals(
        simCountries = listOfNotNull(telephony?.simCountryIso?.takeIf { it.isNotBlank() }),
        networkCountry = telephony?.networkCountryIso?.takeIf { it.isNotBlank() },
        localeCountry = locale().country.takeIf { it.isNotBlank() },
    )
}

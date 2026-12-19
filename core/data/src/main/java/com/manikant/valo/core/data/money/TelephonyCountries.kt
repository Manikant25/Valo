package com.manikant.valo.core.data.money

import android.content.Context
import android.telephony.TelephonyManager

/** The SIM's and the network's country from [TelephonyManager]; needs no permission. */
internal class TelephonyCountries(private val context: Context) : DeviceCountries {
    override fun countries(): List<String> {
        val telephony = context.getSystemService(TelephonyManager::class.java) ?: return emptyList()
        return listOf(
            runCatching { telephony.simCountryIso }.getOrNull(),
            runCatching { telephony.networkCountryIso }.getOrNull(),
        ).mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
    }
}

package com.manikant.valo.domain.ingest

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.packs.india.IndiaPack
import kotlinx.datetime.TimeZone

/** The India pack alone: what the India tests ran with before its rules moved into the pack. */
val INDIA = ActiveRegions(listOf(IndiaPack))

/** The zone the India tests' messages arrive in. */
val INDIA_ZONE: TimeZone = TimeZone.of("Asia/Kolkata")

/** The default config with the India pack on, in rupees. */
val INDIA_CONFIG = IngestConfig(regions = INDIA, homeCurrency = Currency.INR, zone = INDIA_ZONE)

/** No pack, with the India tests' home currency and zone. */
val NO_PACK_CONFIG = IngestConfig(regions = ActiveRegions.NONE, homeCurrency = Currency.INR, zone = INDIA_ZONE)

/** How the India tests read amounts: printed currency, else rupees. */
val INDIA_CURRENCIES = INDIA_CONFIG.currencies

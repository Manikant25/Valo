package com.manikant.valo.domain.ingest

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.packs.india.IndiaPack

/** The India pack alone: what the India tests ran with before its rules moved into the pack. */
val INDIA = ActiveRegions(listOf(IndiaPack))

/** The default config with the India pack on, in rupees. */
val INDIA_CONFIG = IngestConfig(regions = INDIA, homeCurrency = Currency.INR)

/** No pack, with the India tests' home currency. */
val NO_PACK_CONFIG = IngestConfig(regions = ActiveRegions.NONE, homeCurrency = Currency.INR)

/** How the India tests read amounts: printed currency, else rupees. */
val INDIA_CURRENCIES = INDIA_CONFIG.currencies

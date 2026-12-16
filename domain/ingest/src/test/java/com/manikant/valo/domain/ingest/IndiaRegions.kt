package com.manikant.valo.domain.ingest

import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.packs.india.IndiaPack

/** The India pack alone: what the India tests ran with before its rules moved into the pack. */
val INDIA = ActiveRegions(listOf(IndiaPack))

/** The default config with the India pack on. */
val INDIA_CONFIG = IngestConfig(regions = INDIA)

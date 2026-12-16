package com.manikant.valo.core.data

import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.packs.india.IndiaPack

/** The India pack alone, as the app reads the generator's Indian personas. */
val INDIA = ActiveRegions(listOf(IndiaPack))

/** Real capture with the India pack on. */
val INDIA_PACKS = RegionPackSource { INDIA }

package com.manikant.valo.domain.ledger.golden

import com.manikant.valo.domain.ledger.merchant.MerchantAliases
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.packs.india.IndiaPack

/** The India pack alone: what the India tests ran with before its rules moved into the pack. */
val INDIA = ActiveRegions(listOf(IndiaPack))

/** The India pack's merchant clean-up. */
val INDIA_ALIASES = MerchantAliases(INDIA)

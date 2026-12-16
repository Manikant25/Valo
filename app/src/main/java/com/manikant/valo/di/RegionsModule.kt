package com.manikant.valo.di

import com.manikant.valo.capture.notifications.PaymentAppAllowList
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.regions.RegionPack
import com.manikant.valo.domain.regions.RegionPackRegistry
import com.manikant.valo.packs.india.IndiaPack
import org.koin.dsl.module

/** Every region pack this build bundles (PROJECT §4). Add a pack here and to `:app`'s dependencies. */
val BUNDLED_PACKS: List<RegionPack> = listOf(IndiaPack)

/**
 * The region packs, wired into the core: `core:*` and `domain:*` never name a pack. The
 * generator's personas are Indian, so they are always read with the India pack.
 */
val regionsModule = module {
    single { RegionPackRegistry(BUNDLED_PACKS) }
    single { FixtureRegions(get<RegionPackRegistry>().select(setOf(IndiaPack.id))) }
    single<RegionPackSource> {
        val india = get<RegionPackRegistry>().select(setOf(IndiaPack.id))
        RegionPackSource { india }
    }
    // Every bundled pack's bank and payment apps: the listener filters before any pack is chosen.
    single { PaymentAppAllowList(get<RegionPackRegistry>().available.flatMapTo(sortedSetOf()) { it.notificationApps }) }
}

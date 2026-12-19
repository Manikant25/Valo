package com.manikant.valo.core.data.regions

import com.manikant.valo.domain.regions.ActiveRegions

/**
 * The region packs the pipeline reads messages with (PROJECT §4). Asked whenever a session
 * starts (restore, real capture, a clear), so a change applies from the next one.
 */
fun interface RegionPackSource {
    suspend fun activeRegions(): ActiveRegions

    companion object {
        /** No pack: generic rules, then the model, then learned templates, then review. */
        val NONE = RegionPackSource { ActiveRegions.NONE }
    }
}

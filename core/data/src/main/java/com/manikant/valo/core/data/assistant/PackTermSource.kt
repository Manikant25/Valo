package com.manikant.valo.core.data.assistant

import com.manikant.valo.ai.assistant.TermSource
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.domain.regions.ActiveRegions
import com.manikant.valo.domain.tools.CoreTerms
import com.manikant.valo.domain.tools.FilterTerm

/** The chat's fuzzy terms: the core's, then each active pack's words and merchants for them. */
class PackTermSource(private val regions: RegionPackSource) : TermSource {

    override suspend fun terms(): List<FilterTerm> = terms(regions.activeRegions())

    companion object {
        fun terms(active: ActiveRegions): List<FilterTerm> = CoreTerms.ALL + active.packs.flatMap { pack ->
            pack.chatTerms.map { FilterTerm(it.concept, it.phrases, it.categories, it.merchants) }
        }
    }
}

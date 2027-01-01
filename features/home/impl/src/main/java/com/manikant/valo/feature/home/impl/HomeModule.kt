package com.manikant.valo.feature.home.impl

import com.manikant.valo.feature.home.impl.coverage.CoverageViewModel
import com.manikant.valo.feature.home.impl.review.MonthlyReviewViewModel
import com.manikant.valo.feature.home.impl.trends.TrendsViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

/** Home's Koin module, added to the graph by `:app`. The data comes from `:core:data`'s `dataModule`. */
val homeModule = module {
    viewModelOf(::HomeViewModel)
    viewModelOf(::CoverageViewModel)
    viewModelOf(::MonthlyReviewViewModel)
    viewModelOf(::TrendsViewModel)
}

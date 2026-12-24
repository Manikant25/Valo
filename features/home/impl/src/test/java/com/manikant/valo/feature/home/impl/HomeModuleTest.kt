package com.manikant.valo.feature.home.impl

import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.data.review.MonthlyReviewRepository
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class HomeModuleTest {

    /** Core modules provide the rest when `:app` assembles the graph; list only those types here. */
    @Test
    fun homeModuleNeedsOnlyCoreBindings() {
        homeModule.verify(
            extraTypes = listOf(
                AppPreferencesRepository::class,
                HomeRepository::class,
                SafeToSpendSource::class,
                NumberReportStore::class,
                MonthlyReviewRepository::class,
            ),
        )
    }
}

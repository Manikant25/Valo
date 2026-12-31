package com.manikant.valo.feature.accounts.impl

import com.manikant.valo.core.data.pipeline.PipelineRepository
import kotlinx.coroutines.CoroutineDispatcher
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class AccountsModuleTest {

    /**
     * `:core:data`'s `dataModule` provides the repository when `:app` assembles the graph; the
     * module passes the list's worker dispatcher itself.
     */
    @Test
    fun accountsModuleNeedsOnlyThePipeline() {
        accountsModule.verify(extraTypes = listOf(PipelineRepository::class, CoroutineDispatcher::class))
    }
}

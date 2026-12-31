package com.manikant.valo.feature.settings.impl

import android.content.Context
import com.manikant.valo.ai.modelstore.ModelStore
import com.manikant.valo.core.data.fx.DailyRates
import com.manikant.valo.core.data.portability.BackupRepository
import com.manikant.valo.core.data.portability.DeleteEverything
import com.manikant.valo.core.data.portability.SpreadsheetExportRepository
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.data.receipt.ReceiptPhotos
import com.manikant.valo.core.data.regions.BankingRegions
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.feedback.FeedbackExporter
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import com.manikant.valo.feature.settings.api.BackupRestoredListener
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class SettingsModuleTest {

    /**
     * The backup comes from `dataModule`, the model store from `:ai:modelstore`'s module and the
     * context from Koin's Android setup, all added by `:app`.
     */
    @Test
    fun settingsModuleNeedsOnlyTheRepositoriesAndContext() {
        settingsModule.verify(
            extraTypes = listOf(
                BackupRepository::class,
                SpreadsheetExportRepository::class,
                DeleteEverything::class,
                ModelStore::class,
                Context::class,
                CoroutineDispatcher::class,
                NumberReportStore::class,
                FeedbackExporter::class,
                // T-12's daily exchange rates: the switch, and the latest rates' day from DailyRates.
                AppPreferencesRepository::class,
                DailyRates::class,
                Flow::class,
                // Receipt photos (#304): the kept photos, and one photo's id from its route.
                ReceiptPhotos::class,
                String::class,
                // getAll(): a restore may have no listener at all.
                BackupRestoredListener::class,
                // Region and currency (#243 QA-31): where the user may bank and their profile.
                BankingRegions::class,
                UserProfileRepository::class,
                // Delete everything reads the model file through a function (#243 QA-63).
                Function0::class,
            ),
        )
    }
}

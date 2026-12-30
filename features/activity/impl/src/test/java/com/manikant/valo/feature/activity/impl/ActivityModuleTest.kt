package com.manikant.valo.feature.activity.impl

import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.quickadd.QuickAddReader
import com.manikant.valo.core.data.quickadd.QuickAddSaver
import com.manikant.valo.core.data.quickadd.VoiceInput
import com.manikant.valo.core.data.receipt.ReceiptPhotos
import com.manikant.valo.core.data.receipt.ReceiptReader
import com.manikant.valo.core.data.receipt.ReceiptSaver
import com.manikant.valo.core.data.time.TimeZoneSource
import com.manikant.valo.core.datastore.feedback.NumberReportStore
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class ActivityModuleTest {

    /**
     * The reader, the saver and the recognizer come from `:core:data`'s module when `:app` assembles the graph;
     * the listening language (a `() -> String`) is built in the definition, and so are receipt
     * scanning's home currency, today and photo clean-up; the list reads the pipeline.
     */
    @Test
    fun activityModuleNeedsOnlyCoreBindings() {
        activityModule.verify(
            extraTypes = listOf(
                PipelineRepository::class,
                NumberReportStore::class,
                QuickAddReader::class,
                QuickAddSaver::class,
                VoiceInput::class,
                Function0::class,
                ReceiptReader::class,
                ReceiptPhotos::class,
                ReceiptSaver::class,
                HomeCurrencySource::class,
                TimeZoneSource::class,
                Function1::class,
                android.content.Context::class,
            ),
        )
    }
}

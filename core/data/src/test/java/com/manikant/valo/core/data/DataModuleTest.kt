package com.manikant.valo.core.data

import com.manikant.valo.capture.statements.PdfStatementImporter
import com.manikant.valo.capture.statements.StatementImporter
import com.manikant.valo.core.data.assistant.ExampleEmbedderSource
import com.manikant.valo.core.data.llm.ExtractionModel
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.model.TransactionSource
import com.manikant.valo.core.security.DatabaseKeyEraser
import com.manikant.valo.domain.regions.RegionPackRegistry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class DataModuleTest {

    /**
     * The importers, the capture sources, the model's runtime, the preferences and the region packs come
     * from the modules `:app` adds next to this one;
     * the repository's scope and dispatcher are built in its definition.
     */
    @Test
    fun dataModuleNeedsOnlyTheImportersAndSources() {
        dataModule.verify(
            extraTypes = listOf(
                StatementImporter::class,
                PdfStatementImporter::class,
                TransactionSource::class,
                ExtractionModel::class,
                ExampleEmbedderSource::class,
                AppPreferencesRepository::class,
                DatabaseKeyEraser::class,
                RegionPackRegistry::class,
                FixtureRegions::class,
                CoroutineScope::class,
                CoroutineDispatcher::class,
            ),
        )
    }
}

package com.manikant.valo.core.data

import com.manikant.valo.capture.statements.PdfStatementImporter
import com.manikant.valo.capture.statements.StatementImporter
import com.manikant.valo.core.model.TransactionSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify

@OptIn(KoinExperimentalAPI::class)
class DataModuleTest {

    /**
     * The importers and the capture sources come from the modules `:app` adds next to this one;
     * the repository's scope and dispatcher are built in its definition.
     */
    @Test
    fun dataModuleNeedsOnlyTheImportersAndSources() {
        dataModule.verify(
            extraTypes = listOf(
                StatementImporter::class,
                PdfStatementImporter::class,
                TransactionSource::class,
                CoroutineScope::class,
                CoroutineDispatcher::class,
            ),
        )
    }
}

package com.manikant.valo.core.data

import com.manikant.valo.core.data.fixture.AssetFixtureFiles
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.statement.ImporterStatementReader
import com.manikant.valo.core.data.statement.StatementReader
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.database.RoomLedgerStore
import com.manikant.valo.core.database.ValoDatabaseProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/**
 * The data layer. Needs `databaseModule`, `statementsModule` and the capture sources bound as
 * `TransactionSource`. Nothing is created until a screen asks for the repository; creating it
 * reads the stored ledger and starts live capture.
 */
val dataModule = module {
    single<LedgerStore> {
        val provider = get<ValoDatabaseProvider>()
        RoomLedgerStore(database = { provider.database }, ioDispatcher = Dispatchers.IO)
    }
    single<FixtureFiles> { AssetFixtureFiles(androidContext().assets) }
    single<StatementReader> { ImporterStatementReader(csv = get(), pdf = get()) }
    single<PipelineRepository> {
        DefaultPipelineRepository(
            store = get(),
            sources = getAll(),
            fixtureFiles = get(),
            statementReader = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            workDispatcher = Dispatchers.Default,
        )
    }
}

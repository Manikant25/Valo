package com.manikant.valo.core.data

import com.manikant.valo.core.data.fixture.AssetFixtureFiles
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.home.DefaultHomeRepository
import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.NotAvailableSafeToSpendSource
import com.manikant.valo.core.data.home.SafeToSpendSource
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
import kotlin.time.Clock

/**
 * The data layer. Needs `databaseModule`, `statementsModule` and the capture sources bound as
 * `TransactionSource`. Nothing is created until a screen asks for the repository; creating it
 * reads the stored ledger and starts live capture. Home's snapshot is worked out from the
 * repository's ledger and cached for every screen that shows it.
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
    single<HomeRepository> {
        DefaultHomeRepository(
            pipeline = get(),
            clock = Clock.System,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            workDispatcher = Dispatchers.Default,
        )
    }
    // Replaced by the SafeToSpend engine's source once it is wired in (#29).
    single<SafeToSpendSource> { NotAvailableSafeToSpendSource() }
}

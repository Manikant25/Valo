package com.manikant.valo.core.data

import android.app.ActivityManager
import android.app.NotificationManager
import android.app.job.JobScheduler
import com.manikant.valo.ai.assistant.FileExampleVectorStore
import com.manikant.valo.ai.assistant.review.MonthlyReviewWriter
import com.manikant.valo.core.data.assistant.AssistantMemoryTrim
import com.manikant.valo.core.data.assistant.AssistantRuntime
import com.manikant.valo.core.data.assistant.ChatFailureLog
import com.manikant.valo.core.data.assistant.ChatHistory
import com.manikant.valo.core.data.assistant.DefaultNoteRepository
import com.manikant.valo.core.data.assistant.GoalSource
import com.manikant.valo.core.data.assistant.NoteRepository
import com.manikant.valo.core.data.assistant.OnDeviceAssistantRuntime
import com.manikant.valo.core.data.assistant.PackExampleSelector
import com.manikant.valo.core.data.assistant.PackNoteCommands
import com.manikant.valo.core.data.assistant.PackSafety
import com.manikant.valo.core.data.assistant.PackTermSource
import com.manikant.valo.core.data.assistant.SafetySource
import com.manikant.valo.core.data.assistant.StoredChatHistory
import com.manikant.valo.core.data.fixture.AssetFixtureFiles
import com.manikant.valo.core.data.fixture.FixtureFiles
import com.manikant.valo.core.data.fx.DailyRates
import com.manikant.valo.core.data.fx.HttpsRateFile
import com.manikant.valo.core.data.fx.RateDownloadScheduler
import com.manikant.valo.core.data.fx.RateFile
import com.manikant.valo.core.data.fx.WorkManagerRateScheduler
import com.manikant.valo.core.data.home.DefaultHomeRepository
import com.manikant.valo.core.data.home.EngineSafeToSpendSource
import com.manikant.valo.core.data.home.HomeRepository
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.data.home.SetAsideSource
import com.manikant.valo.core.data.llm.AssetExtractionPrompts
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.llm.ExtractionPromptSource
import com.manikant.valo.core.data.llm.ModelWorkScheduler
import com.manikant.valo.core.data.llm.WorkManagerModelWorkScheduler
import com.manikant.valo.core.data.money.DeviceCountries
import com.manikant.valo.core.data.money.HomeCurrencySource
import com.manikant.valo.core.data.money.PreferencesHomeCurrency
import com.manikant.valo.core.data.pipeline.DefaultPipelineRepository
import com.manikant.valo.core.data.pipeline.PipelineGate
import com.manikant.valo.core.data.pipeline.PipelineRepository
import com.manikant.valo.core.data.pipeline.SealedCaptureQueue
import com.manikant.valo.core.data.pipeline.unlockEvents
import com.manikant.valo.core.data.plan.DefaultPlanRepository
import com.manikant.valo.core.data.plan.PlanRepository
import com.manikant.valo.core.data.portability.AppDataWipe
import com.manikant.valo.core.data.portability.BackupRepository
import com.manikant.valo.core.data.portability.CsvSpreadsheetExport
import com.manikant.valo.core.data.portability.DefaultBackupRepository
import com.manikant.valo.core.data.portability.DeleteEverything
import com.manikant.valo.core.data.portability.SpreadsheetExportRepository
import com.manikant.valo.core.data.profile.DefaultUserProfileRepository
import com.manikant.valo.core.data.profile.OwnerNameSource
import com.manikant.valo.core.data.profile.UserProfileRepository
import com.manikant.valo.core.data.quickadd.OnDeviceVoiceInput
import com.manikant.valo.core.data.quickadd.ParserQuickAddReader
import com.manikant.valo.core.data.quickadd.PipelineQuickAddSaver
import com.manikant.valo.core.data.quickadd.QuickAddReader
import com.manikant.valo.core.data.quickadd.QuickAddSaver
import com.manikant.valo.core.data.quickadd.VoiceInput
import com.manikant.valo.core.data.receipt.DefaultReceiptReader
import com.manikant.valo.core.data.receipt.ImageDecoderReceiptPhotoCompressor
import com.manikant.valo.core.data.receipt.MlKitReceiptTextReader
import com.manikant.valo.core.data.receipt.QuickAddReceiptSaver
import com.manikant.valo.core.data.receipt.ReceiptPhotos
import com.manikant.valo.core.data.receipt.ReceiptReader
import com.manikant.valo.core.data.receipt.ReceiptSaver
import com.manikant.valo.core.data.receipt.ReceiptTextReader
import com.manikant.valo.core.data.receipt.StoredReceiptPhotos
import com.manikant.valo.core.data.regions.BankingRegions
import com.manikant.valo.core.data.regions.DeviceBankingRegions
import com.manikant.valo.core.data.regions.DeviceRegionSignals
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.core.data.regions.PreferencesRegionPacks
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.core.data.review.DefaultMonthlyReviewRepository
import com.manikant.valo.core.data.review.MonthlyReviewRepository
import com.manikant.valo.core.data.speech.OnDeviceSpeechOutput
import com.manikant.valo.core.data.speech.PreferencesReadAloudSetting
import com.manikant.valo.core.data.speech.ReadAloudSetting
import com.manikant.valo.core.data.speech.SpeechOutput
import com.manikant.valo.core.data.statement.ImporterStatementReader
import com.manikant.valo.core.data.statement.StatementReader
import com.manikant.valo.core.data.time.DeviceTimeZone
import com.manikant.valo.core.data.time.TimeZoneSource
import com.manikant.valo.core.database.LedgerStore
import com.manikant.valo.core.database.ModelAnswerStore
import com.manikant.valo.core.database.PlanStore
import com.manikant.valo.core.database.ReceiptPhotoStore
import com.manikant.valo.core.database.ReferenceRateStore
import com.manikant.valo.core.database.RoomChatStore
import com.manikant.valo.core.database.RoomLedgerStore
import com.manikant.valo.core.database.RoomModelAnswerStore
import com.manikant.valo.core.database.RoomNoteStore
import com.manikant.valo.core.database.RoomPlanStore
import com.manikant.valo.core.database.RoomProfileStore
import com.manikant.valo.core.database.RoomReceiptPhotoStore
import com.manikant.valo.core.database.RoomReferenceRateStore
import com.manikant.valo.core.database.ValoDatabase
import com.manikant.valo.core.database.ValoDatabaseProvider
import com.manikant.valo.core.database.archive.ArchiveTableStore
import com.manikant.valo.core.database.export.RoomExportSource
import com.manikant.valo.core.security.DatabaseKeyEraser
import com.manikant.valo.core.security.SealedBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.map
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.io.File
import java.time.ZoneId
import kotlin.time.Clock

/** The sealed messages waiting for the ledger, in `noBackupFilesDir`: useless without this phone's Keystore. */
private const val CAPTURE_QUEUE_DIR = "capture-queue"

/**
 * The data layer. Needs `databaseModule`, `dataStoreModule` (the home currency and region-pack settings),
 * `statementsModule`, the capture sources bound as `TransactionSource`, the bundled packs'
 * `RegionPackRegistry` and the personas' `FixtureRegions` (which `:app` wires), and an
 * `ExtractionModel`: the on-device model's runtime, or
 * `NoExtractionModel` in builds without one (templates only). Nothing is created until a screen
 * asks for the repository; creating it reads the stored ledger and starts live capture. Home's
 * snapshot is worked out from the repository's ledger and cached for every screen that shows it.
 * The assistant shares the extraction model through `ExtractionModelHost`, and picks its examples
 * with the `ExampleEmbedderSource` `:app` binds (`ExampleEmbedderSource.NONE` for word overlap).
 * The user's notes (`NoteRepository`) are saved from the chat and edited in "What Valo knows".
 * The backup file (`BackupRepository`, APP_SPEC D-03) reads and replaces the database's tables;
 * the spreadsheet export (`SpreadsheetExportRepository`, D-04) pages through them; Delete
 * everything (`DeleteEverything`, T-10) needs `securityModule`'s `DatabaseKeyEraser`. Live
 * messages that arrive before the ledger opens wait, sealed by `securityModule`'s `SealedBox`, in
 * `noBackupFilesDir` (#192). The monthly review (`MonthlyReviewRepository`, H-04) composes its
 * facts from the same ledger and Plan's goals, and has the shared model rewrite them.
 */
val dataModule = module {
    single<LedgerStore> {
        val provider = get<ValoDatabaseProvider>()
        RoomLedgerStore(database = { provider.database }, ioDispatcher = Dispatchers.IO)
    }
    single<FixtureFiles> { AssetFixtureFiles(androidContext().assets) }
    single<StatementReader> { ImporterStatementReader(csv = get(), pdf = get()) }
    single<ModelAnswerStore> {
        val provider = get<ValoDatabaseProvider>()
        RoomModelAnswerStore(database = { provider.database }, ioDispatcher = Dispatchers.IO)
    }
    single<ChatHistory> {
        val provider = get<ValoDatabaseProvider>()
        StoredChatHistory(RoomChatStore(database = { provider.database }, ioDispatcher = Dispatchers.IO))
    }
    single<NoteRepository> {
        val provider = get<ValoDatabaseProvider>()
        DefaultNoteRepository(
            store = RoomNoteStore(database = { provider.database }, ioDispatcher = Dispatchers.IO),
            clock = Clock.System,
        )
    }
    single<UserProfileRepository> {
        val provider = get<ValoDatabaseProvider>()
        DefaultUserProfileRepository(RoomProfileStore(database = { provider.database }, ioDispatcher = Dispatchers.IO))
    }
    single<ReferenceRateStore> {
        val provider = get<ValoDatabaseProvider>()
        RoomReferenceRateStore(database = { provider.database }, ioDispatcher = Dispatchers.IO)
    }
    single<RateFile> { HttpsRateFile() }
    single<RateDownloadScheduler> { WorkManagerRateScheduler(androidContext()) }
    single {
        DailyRates(preferences = get(), store = get(), file = get(), scheduler = get(), ioDispatcher = Dispatchers.IO)
    }
    // Shared by the pipeline and the restore, without making the pipeline start for a restore.
    single { PipelineGate() }
    single<BackupRepository> {
        val provider = get<ValoDatabaseProvider>()
        DefaultBackupRepository(
            tables = ArchiveTableStore(database = { provider.database }, ioDispatcher = Dispatchers.IO),
            preferences = get(),
            clock = Clock.System,
            workDispatcher = Dispatchers.IO,
            pipeline = get(),
            // Features' own settings, such as the alerts' switches (#243 QA-63); none is required.
            sections = getAll(),
        )
    }
    single<SpreadsheetExportRepository> {
        val provider = get<ValoDatabaseProvider>()
        CsvSpreadsheetExport(
            source = RoomExportSource(database = { provider.database }, ioDispatcher = Dispatchers.IO),
            clock = Clock.System,
            zone = ZoneId::systemDefault,
            workDispatcher = Dispatchers.IO,
        )
    }
    single<DeleteEverything> {
        val context = androidContext()
        val databaseKey = get<DatabaseKeyEraser>()
        val captureQueue = get<SealedBox>()
        AppDataWipe(
            // The database key, and the key pair that seals messages waiting for an unlock.
            keyEraser = {
                try {
                    databaseKey.erase()
                } finally {
                    captureQueue.deleteKeys()
                }
            },
            systemClear = { context.getSystemService(ActivityManager::class.java).clearApplicationUserData() },
            // Only if Android refuses: every directory the app writes to, the model's included.
            dataDirs = {
                listOfNotNull(
                    context.filesDir,
                    context.noBackupFilesDir,
                    context.cacheDir,
                    context.codeCacheDir,
                    context.getDatabasePath(ValoDatabase.FILE_NAME).parentFile,
                    File(context.dataDir, "shared_prefs"),
                ) + context.getExternalFilesDirs(null).filterNotNull() + context.externalCacheDirs.filterNotNull()
            },
            workDispatcher = Dispatchers.IO,
            // When the model is kept Android's clear can't run: cancel its jobs and notifications here.
            appCleanup = {
                context.getSystemService(JobScheduler::class.java)?.cancelAll()
                context.getSystemService(NotificationManager::class.java)?.cancelAll()
            },
        )
    }
    // The device's zone, read each time it is asked for: days, months and cycles follow it (QA-25).
    single<TimeZoneSource> { DeviceTimeZone(androidContext()) }
    single<QuickAddReader> { ParserQuickAddReader(homeCurrency = get(), timeZone = get<TimeZoneSource>()::zone) }
    single<QuickAddSaver> { PipelineQuickAddSaver(pipeline = get()) }
    single<ReceiptReader> {
        DefaultReceiptReader(text = get(), homeCurrency = get(), timeZone = get<TimeZoneSource>()::zone)
    }
    single<ReceiptPhotoStore> {
        val provider = get<ValoDatabaseProvider>()
        RoomReceiptPhotoStore(database = { provider.database }, ioDispatcher = Dispatchers.IO)
    }
    single<ReceiptSaver> {
        QuickAddReceiptSaver(
            quickAdd = get(),
            photos = get(),
            compressor = ImageDecoderReceiptPhotoCompressor(androidContext()),
        )
    }
    single<ReceiptPhotos> { StoredReceiptPhotos(store = get()) }
    single<VoiceInput> { OnDeviceVoiceInput(androidContext()) }
    single<ReceiptTextReader> { MlKitReceiptTextReader(androidContext()) }
    single<SpeechOutput> { OnDeviceSpeechOutput(androidContext()) }
    single<ReadAloudSetting> { PreferencesReadAloudSetting(preferences = get()) }
    single<ExtractionPromptSource> { AssetExtractionPrompts(androidContext().assets) }
    single { ExtractionModelHost(model = get(), prompts = get(), ioDispatcher = Dispatchers.IO) }
    single<ModelWorkScheduler> { WorkManagerModelWorkScheduler(androidContext()) }
    single<HomeCurrencySource> {
        val signals = DeviceRegionSignals(androidContext())
        PreferencesHomeCurrency(
            preferences = get(),
            countries = DeviceCountries { signals().let { it.simCountries + listOfNotNull(it.networkCountry) } },
        )
    }
    single<RegionPackSource> {
        PreferencesRegionPacks(preferences = get(), registry = get(), signals = DeviceRegionSignals(androidContext()))
    }
    // Where the user may bank: onboarding (O-01) and Settings → Region and currency (#243 QA-31).
    factory<BankingRegions> { DeviceBankingRegions(androidContext(), registry = get()) }
    single<PipelineRepository> {
        DefaultPipelineRepository(
            store = get(),
            sources = getAll(),
            fixtureFiles = get(),
            statementReader = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            workDispatcher = Dispatchers.Default,
            model = get(),
            answers = get(),
            modelWorkScheduler = get(),
            homeCurrency = get(),
            regions = get(),
            fixtureRegions = get<FixtureRegions>().regions,
            gate = get(),
            captureQueue = SealedCaptureQueue(
                directory = { File(androidContext().noBackupFilesDir, CAPTURE_QUEUE_DIR) },
                box = get(),
            ),
            unlocks = unlockEvents(androidContext()),
            referenceRates = get<DailyRates>().rates,
            zones = get(),
            clock = Clock.System,
            ownerNames = OwnerNameSource.of(get()),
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
    single<SafeToSpendSource> {
        EngineSafeToSpendSource(
            pipeline = get(),
            clock = Clock.System,
            workDispatcher = Dispatchers.Default,
            setAsides = get(),
        )
    }
    // The goals' savings and the safety buffer, kept back from safe-to-spend on Home and in the chat.
    single<SetAsideSource> { SetAsideSource.of(plan = get(), profile = get()) }
    // One store for Plan and the chat's goals.
    single<PlanStore> {
        val provider = get<ValoDatabaseProvider>()
        RoomPlanStore(database = { provider.database }, ioDispatcher = Dispatchers.IO)
    }
    single<PlanRepository> {
        DefaultPlanRepository(
            pipeline = get(),
            store = get(),
            clock = Clock.System,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            workDispatcher = Dispatchers.Default,
            moneyMonth = get<UserProfileRepository>().profile.map { it.effectiveMoneyMonth },
            safetyBuffer = get<UserProfileRepository>().profile.map { it.safetyBuffer },
        )
    }
    // One gate for the chat and K-03 scam check, made again only when the packs change.
    single<SafetySource> { PackSafety(regions = get()) }
    single<AssistantRuntime> {
        OnDeviceAssistantRuntime(
            host = get(),
            pipeline = get<PipelineRepository>().state,
            clock = Clock.System,
            toolDispatcher = Dispatchers.Default,
            examples = PackExampleSelector(
                regions = get(),
                embedders = get(),
                // Derived from the bank and the model, so it stays out of backups.
                vectors = FileExampleVectorStore(
                    File(androidContext().noBackupFilesDir, "assistant/example_vectors.bin"),
                ),
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            ),
            terms = PackTermSource(regions = get()),
            notes = get(),
            noteCommands = PackNoteCommands(regions = get()),
            safety = get(),
            goals = GoalSource.of(get()),
            regions = get(),
            log = ChatFailureLog.LOGCAT,
            warmScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            setAsides = get(),
        ).also { runtime -> androidContext().registerComponentCallbacks(AssistantMemoryTrim(runtime)) }
    }
    single<MonthlyReviewRepository> {
        val host = get<ExtractionModelHost>()
        DefaultMonthlyReviewRepository(
            pipeline = get<PipelineRepository>().state,
            plan = get(),
            // The model the chat and extraction share; null in lite mode.
            writer = MonthlyReviewWriter(model = { host.engine() }),
            clock = Clock.System,
            workDispatcher = Dispatchers.Default,
        )
    }
}

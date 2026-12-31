package com.manikant.valo.feature.debug.impl

import android.content.Context
import com.manikant.valo.ai.assistant.FileExampleVectorStore
import com.manikant.valo.core.data.assistant.PackExampleSelector
import com.manikant.valo.core.data.assistant.PackSafety
import com.manikant.valo.core.data.assistant.PackTermSource
import com.manikant.valo.core.data.llm.ExtractionModelHost
import com.manikant.valo.core.data.pipeline.PersonaToolLedgers
import com.manikant.valo.core.data.regions.FixtureRegions
import com.manikant.valo.core.data.regions.RegionPackSource
import com.manikant.valo.feature.debug.impl.accounts.AccountLedgerViewModel
import com.manikant.valo.feature.debug.impl.accounts.AccountsViewModel
import com.manikant.valo.feature.debug.impl.hub.HubViewModel
import com.manikant.valo.feature.debug.impl.messages.MessageDetailViewModel
import com.manikant.valo.feature.debug.impl.messages.MessagesViewModel
import com.manikant.valo.feature.debug.impl.month.MonthViewModel
import com.manikant.valo.feature.debug.impl.perf.AndroidThermalProbe
import com.manikant.valo.feature.debug.impl.perf.ExternalPerfFiles
import com.manikant.valo.feature.debug.impl.perf.PerfFiles
import com.manikant.valo.feature.debug.impl.perf.PerfModelOverride
import com.manikant.valo.feature.debug.impl.perf.PerfRunViewModel
import com.manikant.valo.feature.debug.impl.perf.ThermalProbe
import com.manikant.valo.feature.debug.impl.playground.AssetPlaygroundAssets
import com.manikant.valo.feature.debug.impl.playground.ChatViewModel
import com.manikant.valo.feature.debug.impl.playground.ExtractViewModel
import com.manikant.valo.feature.debug.impl.playground.ModelViewModel
import com.manikant.valo.feature.debug.impl.playground.PlaygroundAssets
import com.manikant.valo.feature.debug.impl.playground.PlaygroundEngine
import com.manikant.valo.feature.debug.impl.review.ReviewViewModel
import com.manikant.valo.feature.debug.impl.sources.SourcesViewModel
import com.manikant.valo.feature.debug.impl.spotcheck.DeviceInfo
import com.manikant.valo.feature.debug.impl.spotcheck.ExternalSpotCheckFiles
import com.manikant.valo.feature.debug.impl.spotcheck.SpotCheckFiles
import com.manikant.valo.feature.debug.impl.spotcheck.SpotCheckRunner
import com.manikant.valo.feature.debug.impl.spotcheck.SpotCheckRunners
import com.manikant.valo.feature.debug.impl.spotcheck.SpotCheckViewModel
import com.manikant.valo.feature.debug.impl.statement.ImportViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import java.io.File

/**
 * The developer screens' Koin module; `:app` adds it, with `:core:data`'s, in debug builds only.
 * The LLM playground also needs a `PlaygroundRuntime`, which `:app` binds to LiteRT-LM.
 */
val debugModule = module {
    viewModel { HubViewModel(get(), Dispatchers.Default) }
    viewModel { SourcesViewModel(get(), Dispatchers.Default) }
    viewModelOf(::ImportViewModel)
    viewModelOf(::ReviewViewModel)
    viewModel { MonthViewModel(get(), Dispatchers.Default) }
    viewModel { AccountsViewModel(get(), Dispatchers.Default) }
    viewModel { (id: String) -> AccountLedgerViewModel(id, get()) }
    viewModelOf(::MessagesViewModel)
    viewModel { (id: String) -> MessageDetailViewModel(id, get()) }

    single { PlaygroundEngine(get(), CoroutineScope(SupervisorJob() + Dispatchers.IO)) }
    single<PlaygroundAssets> { AssetPlaygroundAssets(get<Context>().assets) }
    viewModel { ModelViewModel(get(), get(), Dispatchers.IO) }
    viewModel { ChatViewModel(get(), get(), Dispatchers.IO) }
    viewModel { ExtractViewModel(get(), get(), get(), get(), Dispatchers.IO) }

    // The S5 spot check: the chat's and the pipeline's own pieces over the personas' packs, so a run
    // reads the same with any packs on; its examples get their own vector file next to the chat's.
    single { PersonaToolLedgers(get(), get()) }
    single<SpotCheckFiles> { ExternalSpotCheckFiles(get()) }
    single {
        val context = get<Context>()
        val personas = get<FixtureRegions>().regions
        val packs = RegionPackSource { personas }
        SpotCheckRunners {
            SpotCheckRunner(
                host = get(),
                prompts = get(),
                ledgers = get(),
                examples = PackExampleSelector(
                    regions = packs,
                    embedders = get(),
                    vectors = FileExampleVectorStore(
                        File(context.noBackupFilesDir, "debug/spot_check_example_vectors.bin"),
                    ),
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
                ),
                terms = PackTermSource(packs),
                safety = PackSafety(packs),
                regions = personas,
                toolDispatcher = Dispatchers.Default,
                ioDispatcher = Dispatchers.IO,
            )
        }
    }
    viewModel {
        val context = get<Context>()
        val host = get<ExtractionModelHost>()
        SpotCheckViewModel(
            runners = get(),
            assets = get(),
            files = get(),
            device = { DeviceInfo.of(context) },
            modelVersion = { host.version },
            repository = get(),
            ioDispatcher = Dispatchers.IO,
        )
    }

    // #41 perf runs (PerfRunActivity): the spot check's runner on the model `:app` lets them
    // override (PerfModelOverride; none bound means the run reports that and stops).
    single<ThermalProbe> { AndroidThermalProbe(get()) }
    single<PerfFiles> { ExternalPerfFiles(get()) }
    viewModel { (extras: Map<String, String>) ->
        val context = get<Context>()
        PerfRunViewModel(
            extras = extras,
            runners = get(),
            assets = get(),
            host = get(),
            override = getOrNull<PerfModelOverride>(),
            playground = getOrNull<PlaygroundEngine>(),
            probe = get(),
            files = get(),
            device = { DeviceInfo.of(context) },
            ioDispatcher = Dispatchers.IO,
        )
    }
}

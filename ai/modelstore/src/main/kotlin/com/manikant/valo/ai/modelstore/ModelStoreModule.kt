package com.manikant.valo.ai.modelstore

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module

/** Binds [ModelStore] (Valo's brain download and device gate); `:app` adds it to the graph. */
val modelStoreModule: Module = module {
    single<ModelStore> {
        WorkManagerModelStore(
            context = androidContext(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            ioDispatcher = Dispatchers.IO,
        )
    }
}

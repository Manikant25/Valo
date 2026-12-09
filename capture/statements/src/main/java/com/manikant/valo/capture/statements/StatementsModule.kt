package com.manikant.valo.capture.statements

import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Statement import. Creating the importer does no work; files are read only when imported. */
val statementsModule = module {
    factory { StatementImporter(contentResolver = androidContext().contentResolver, ioDispatcher = Dispatchers.IO) }
}

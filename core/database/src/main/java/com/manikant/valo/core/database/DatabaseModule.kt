package com.manikant.valo.core.database

import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/**
 * The database and its DAOs. Needs `securityModule` for the key. Nothing is opened when these
 * are declared; the splash's unlock task opens the database, and DAOs resolved later reuse it.
 */
val databaseModule = module {
    single { ValoDatabaseProvider(context = androidContext(), keyStore = get(), ioDispatcher = Dispatchers.IO) }
    single { get<ValoDatabaseProvider>().database }

    single { get<ValoDatabase>().instrumentDao() }
    single { get<ValoDatabase>().transactionDao() }
    single { get<ValoDatabase>().cardCycleDao() }
    single { get<ValoDatabase>().merchantDao() }
    single { get<ValoDatabase>().ruleDao() }
    single { get<ValoDatabase>().learnedTemplateDao() }
    single { get<ValoDatabase>().goalDao() }
    single { get<ValoDatabase>().budgetDao() }
    single { get<ValoDatabase>().userNoteDao() }
    single { get<ValoDatabase>().instrumentChoiceDao() }
    single { get<ValoDatabase>().modelAnswerDao() }
    single { get<ValoDatabase>().chatMessageDao() }
}

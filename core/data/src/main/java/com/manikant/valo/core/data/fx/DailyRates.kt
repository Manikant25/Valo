package com.manikant.valo.core.data.fx

import com.manikant.valo.core.database.ReferenceRateStore
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.dailyRates
import com.manikant.valo.core.model.fx.ReferenceRates
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.Koin
import java.io.IOException

/**
 * Daily exchange rates (O-08, T-12), when the user turned them on: once a day the reference-rate
 * file ([RateFile]) is downloaded and its rates are added to the stored ones (older days stay),
 * which every total then converts with. Turning the switch off stops the downloads; rates already stored stay, since
 * they are the same public file for everyone and nothing about the user.
 */
class DailyRates(
    private val preferences: AppPreferencesRepository,
    private val store: ReferenceRateStore,
    private val file: RateFile,
    private val scheduler: RateDownloadScheduler,
    private val ioDispatcher: CoroutineDispatcher,
) {
    /** The stored reference rates, and again after each download. */
    val rates: Flow<ReferenceRates> = store.rates.map { ReferenceRates(it) }

    /** Downloads the file now. `false` when it couldn't be had or held no rate; the stored rates then stay. */
    suspend fun download(): Boolean {
        val text = try {
            withContext(ioDispatcher) { file.fetch() }
        } catch (_: IOException) {
            return false
        }
        val parsed = ReferenceRates.parseEcb(text)
        if (parsed.isNotEmpty()) store.merge(parsed)
        return parsed.isNotEmpty()
    }

    /**
     * Keeps the daily download scheduled while the switch is on, and cancels it when it is turned
     * off. Off at the start needs nothing (nothing was scheduled, or it was cancelled when turned
     * off), so a start with the switch off doesn't wake the scheduler. Never returns.
     */
    suspend fun followSwitch() {
        var first = true
        preferences.dailyRates.collect { on ->
            when {
                on -> scheduler.schedule()
                !first -> scheduler.cancel()
            }
            first = false
        }
    }
}

/** Runs [DailyRates.download] once a day, on any network, while scheduled. */
interface RateDownloadScheduler {
    fun schedule()

    fun cancel()
}

/** Follows the daily-rates switch for as long as the process runs ([DailyRates.followSwitch]), off the main thread. */
fun Koin.startDailyRates() {
    CoroutineScope(Dispatchers.Default).launch { get<DailyRates>().followSwitch() }
}

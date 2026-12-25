package com.manikant.valo.core.database

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.database.fixtures.inMemoryDatabase
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReferenceRateStoreTest {

    private val db = inMemoryDatabase()
    private val store = RoomReferenceRateStore({ db }, Dispatchers.IO)
    private val ledger = RoomLedgerStore({ db }, Dispatchers.IO)
    private val day = LocalDate(2026, 3, 6)

    @After
    fun tearDown() = db.close()

    @Test
    fun aDownloadReplacesTheLastAndLeavesTheBilledRatesAlone() = runTest {
        val billed = FxRate.parse(Currency.USD, Currency.INR, day, "84.2")
        ledger.replaceLedger(StoredLedger.EMPTY.copy(billedRates = listOf(billed)))
        store.replace(listOf(FxRate.parse(Currency.EUR, Currency.USD, day, "1.2")))
        val latest = listOf(
            FxRate.parse(Currency.EUR, Currency.INR, day, "105"),
            FxRate.parse(Currency.EUR, Currency.USD, day, "1.25"),
        )
        store.replace(latest)

        assertEquals(latest, store.rates.first())
        assertEquals(listOf(billed), ledger.loadLedger().billedRates)

        ledger.replaceLedger(StoredLedger.EMPTY)
        assertEquals(latest, store.rates.first())
    }
}

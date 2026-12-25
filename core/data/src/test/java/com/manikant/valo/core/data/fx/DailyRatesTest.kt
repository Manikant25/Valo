package com.manikant.valo.core.data.fx

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.data.portability.MemoryPreferences
import com.manikant.valo.core.database.ReferenceRateStore
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.core.model.fx.FxRate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

@OptIn(ExperimentalCoroutinesApi::class)
class DailyRatesTest {

    private val store = MemoryRateStore()
    private val scheduler = RecordingScheduler()

    /** The ECB file's shape, with made-up rates. */
    private val file = """<Cube><Cube time="2026-03-06"><Cube currency="USD" rate="1.25"/>""" +
        """<Cube currency="INR" rate="105"/></Cube></Cube>"""

    private fun rates(preferences: MemoryPreferences = MemoryPreferences(), fetch: () -> String = { file }) =
        DailyRates(preferences, store, RateFile(fetch), scheduler, StandardTestDispatcher())

    @Test
    fun `a download stores the file's rates, which convert any pair through the euro`() = runTest {
        val daily = DailyRates(MemoryPreferences(), store, { file }, scheduler, StandardTestDispatcher(testScheduler))

        assertTrue(daily.download())

        assertEquals(2, store.rates.value.size)
        val day = LocalDate(2026, 3, 6)
        assertEquals(
            FxRate.of(Currency.USD, Currency.INR, day, 84),
            daily.rates.first().rate(Currency.USD, Currency.INR, day),
        )
    }

    @Test
    fun `a download keeps the older days already stored`() = runTest {
        val older = FxRate.parse(Currency.EUR, Currency.INR, LocalDate(2025, 11, 3), "101")
        store.rates.value = listOf(older)
        val daily = DailyRates(MemoryPreferences(), store, { file }, scheduler, StandardTestDispatcher(testScheduler))

        assertTrue(daily.download())

        assertEquals(3, store.rates.value.size)
        assertTrue(older in store.rates.value)
    }

    @Test
    fun `a failed or empty download keeps the rates already stored`() = runTest {
        val kept = listOf(FxRate.parse(Currency.EUR, Currency.INR, LocalDate(2026, 3, 5), "102"))
        store.rates.value = kept
        val failing =
            DailyRates(MemoryPreferences(), store, {
                throw IOException("offline")
            }, scheduler, StandardTestDispatcher(testScheduler))
        val empty =
            DailyRates(MemoryPreferences(), store, {
                "<html>maintenance</html>"
            }, scheduler, StandardTestDispatcher(testScheduler))

        assertFalse(failing.download())
        assertFalse(empty.download())
        assertEquals(kept, store.rates.value)
    }

    @Test
    fun `the daily download is scheduled while the switch is on and cancelled when turned off`() = runTest {
        val preferences = MemoryPreferences(AppPreferences(dailyRates = false))
        val following = launch { rates(preferences).followSwitch() }
        runCurrent()
        assertEquals("nothing to cancel at a start with the switch off", emptyList<String>(), scheduler.calls)

        preferences.setDailyRates(true)
        runCurrent()
        preferences.setDailyRates(false)
        runCurrent()
        assertEquals(listOf("schedule", "cancel"), scheduler.calls)
        following.cancel()
    }

    @Test
    fun `the file is only asked for over HTTPS from the rate host, and a bad answer is refused`() {
        assertTrue(RateHosts.isAllowed(URL(RateHosts.RATE_FILE)))
        assertFalse(RateHosts.isAllowed(URL("https://ecb.europa.eu.example.com/rates.xml")))
        assertFalse(RateHosts.isAllowed(URL("http://www.ecb.europa.eu/rates.xml")))
        assertFalse(RateHosts.isAllowed(URL("https://www.ecb.europa.eu/rates.xml?user=1")))

        assertEquals(file, HttpsRateFile(openConnection = { FakeConnection(it, 200, file) }).fetch())
        val opened = mutableListOf<URL>()
        val refused = runCatching {
            HttpsRateFile("https://rates.example.com/file.xml", openConnection = {
                opened += it
                FakeConnection(it, 200, file)
            }).fetch()
        }
        assertTrue(refused.exceptionOrNull() is IOException)
        assertTrue("never connected", opened.isEmpty())
        val moved = runCatching { HttpsRateFile(openConnection = { FakeConnection(it, 302, "") }).fetch() }
        assertTrue(moved.exceptionOrNull() is IOException)
        val huge =
            runCatching { HttpsRateFile(openConnection = { FakeConnection(it, 200, "x".repeat(1_100_000)) }).fetch() }
        assertTrue(huge.exceptionOrNull() is IOException)
    }

    private class MemoryRateStore : ReferenceRateStore {
        override val rates = MutableStateFlow<List<FxRate>>(emptyList())

        override suspend fun merge(rates: List<FxRate>) {
            val incoming = rates.map { Triple(it.from, it.to, it.date) }.toSet()
            this.rates.value = this.rates.value.filter { Triple(it.from, it.to, it.date) !in incoming } + rates
        }
    }

    private class RecordingScheduler : RateDownloadScheduler {
        val calls = mutableListOf<String>()

        override fun schedule() {
            calls += "schedule"
        }

        override fun cancel() {
            calls += "cancel"
        }
    }

    private class FakeConnection(url: URL, private val status: Int, private val body: String) : HttpURLConnection(url) {
        override fun getResponseCode() = status

        override fun getInputStream() = body.byteInputStream()

        override fun connect() = Unit

        override fun disconnect() = Unit

        override fun usingProxy() = false
    }
}

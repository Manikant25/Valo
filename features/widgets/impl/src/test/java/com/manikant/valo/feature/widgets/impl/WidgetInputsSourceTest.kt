package com.manikant.valo.feature.widgets.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.datastore.AppLockSettings
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.feature.widgets.impl.glance.DefaultWidgetInputsSource
import com.manikant.valo.feature.widgets.impl.glance.WidgetInputs
import com.manikant.valo.feature.widgets.impl.glance.WidgetModel
import com.manikant.valo.feature.widgets.impl.glance.WidgetMood
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Clock
import kotlin.time.Instant

class WidgetInputsSourceTest {

    private val today = LocalDate(2026, 3, 10)
    private val safe = MutableStateFlow<SafeToSpend>(
        SafeToSpend.Available(today = Money(148_000, Currency.INR), payday = LocalDate(2026, 3, 12)),
    )

    /** How many times the widget is reading the ledger right now. */
    private val ledgerReaders = AtomicInteger(0)
    private val preferences = MutableStateFlow(AppPreferences())
    private val settings = object : WidgetSettingsRepository {
        val value = MutableStateFlow(HideAmounts.WhenLocked)
        override val hideAmounts: Flow<HideAmounts> = value
        override suspend fun setHideAmounts(value: HideAmounts) {
            this.value.value = value
        }
    }
    private val source = DefaultWidgetInputsSource(
        safeToSpend = object : SafeToSpendSource {
            override val safeToSpend: Flow<SafeToSpend> = safe
                .onStart { ledgerReaders.incrementAndGet() }
                .onCompletion { ledgerReaders.decrementAndGet() }
        },
        preferences = preferences,
        settings = settings,
        clock = object : Clock {
            override fun now(): Instant = today.atStartOfDayIn(TimeZone.UTC)
        },
        timeZone = { TimeZone.UTC },
        localeNumbering = { NumberingStyle.International },
    )

    @Test
    fun drawsTheLedgersNumberInTheLocalesNumberingUntilOneIsPicked() = runTest {
        val inputs = source.current()
        assertEquals(
            WidgetModel.Available(amount = "₹1,480", hidden = false, daysToPayday = 2, mood = WidgetMood.Happy),
            source.model(inputs, onLockScreen = false),
        )
        assertEquals(true, (source.model(inputs, onLockScreen = true) as WidgetModel.Available).hidden)
    }

    @Test
    fun privacyModeNumberingAndTheOptionComeFromPreferences() = runTest {
        preferences.value = AppPreferences(privacyMode = true, numberingStyle = NumberingStyle.Indian)
        val inputs = source.current()
        assertEquals(true, inputs.privacyMode)
        assertEquals(true, (source.model(inputs, onLockScreen = false) as WidgetModel.Available).hidden)

        preferences.value = AppPreferences(numberingStyle = NumberingStyle.Indian)
        settings.setHideAmounts(HideAmounts.Never)
        val shown = source.model(source.current(), onLockScreen = true) as WidgetModel.Available
        assertEquals("₹1,480", shown.amount)
        assertEquals(false, shown.hidden)
    }

    @Test
    fun withAppLockOnTheLedgerIsNotReadAndNoAmountIsHeld() = runTest {
        preferences.value = AppPreferences(appLock = AppLockSettings(enabled = true))
        val inputs = source.current()
        assertEquals("answers at once, without waiting for a ledger it doesn't read", 0L, currentTime)
        assertNull(inputs.safeToSpend)
        assertEquals(WidgetModel.Locked, source.model(inputs, onLockScreen = false))
        settings.setHideAmounts(HideAmounts.Never)
        assertEquals(WidgetModel.Locked, source.model(source.current(), onLockScreen = true))
        assertEquals(0, ledgerReaders.get())
    }

    @Test
    fun turningAppLockOnDropsTheAmountAndOffBringsItBack() = runTest {
        val seen = mutableListOf<WidgetInputs>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { source.inputs.collect { seen += it } }
        assertEquals(safe.value, seen.last().safeToSpend)
        assertEquals(1, ledgerReaders.get())

        preferences.value = AppPreferences(appLock = AppLockSettings(enabled = true))
        assertNull(seen.last().safeToSpend)
        assertEquals("stops reading the ledger", 0, ledgerReaders.get())

        preferences.value = AppPreferences(appLock = AppLockSettings(enabled = true), privacyMode = true)
        assertEquals("other preferences don't read it again", 0, ledgerReaders.get())

        preferences.value = AppPreferences()
        assertEquals(safe.value, seen.last().safeToSpend)
        assertEquals(1, ledgerReaders.get())
        job.cancel()
    }
}

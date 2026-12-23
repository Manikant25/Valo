package com.manikant.valo.feature.widgets.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.feature.widgets.impl.glance.DefaultWidgetInputsSource
import com.manikant.valo.feature.widgets.impl.glance.WidgetModel
import com.manikant.valo.feature.widgets.impl.glance.WidgetMood
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Clock
import kotlin.time.Instant

class WidgetInputsSourceTest {

    private val today = LocalDate(2026, 3, 10)
    private val safe = MutableStateFlow<SafeToSpend>(
        SafeToSpend.Available(today = Money(148_000, Currency.INR), payday = LocalDate(2026, 3, 12)),
    )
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
}

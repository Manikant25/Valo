package com.manikant.valo.feature.widgets.impl

import com.manikant.valo.core.common.money.Currency
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.feature.widgets.impl.glance.WidgetInputs
import com.manikant.valo.feature.widgets.impl.glance.WidgetModel
import com.manikant.valo.feature.widgets.impl.glance.WidgetMood
import com.manikant.valo.feature.widgets.impl.glance.amountsHidden
import com.manikant.valo.feature.widgets.impl.glance.widgetModel
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetModelTest {

    private val today = LocalDate(2026, 3, 10)
    private fun rupees(major: Long) = Money(major * 100, Currency.INR)
    private fun available(major: Long, payday: LocalDate? = LocalDate(2026, 3, 19)) =
        SafeToSpend.Available(today = rupees(major), payday = payday)

    @Test
    fun privacyModeHidesWhateverTheOptionSays() {
        HideAmounts.entries.forEach { option ->
            assertTrue(amountsHidden(privacyMode = true, option = option, onLockScreen = false))
            assertTrue(amountsHidden(privacyMode = true, option = option, onLockScreen = true))
        }
    }

    @Test
    fun theDefaultHidesOnTheLockScreenOnly() {
        assertTrue(amountsHidden(privacyMode = false, option = HideAmounts.WhenLocked, onLockScreen = true))
        assertFalse(amountsHidden(privacyMode = false, option = HideAmounts.WhenLocked, onLockScreen = false))
    }

    @Test
    fun alwaysAndNeverMeanWhatTheySay() {
        assertTrue(amountsHidden(privacyMode = false, option = HideAmounts.Always, onLockScreen = false))
        assertFalse(amountsHidden(privacyMode = false, option = HideAmounts.Never, onLockScreen = true))
    }

    @Test
    fun aShownAmountIsFormattedWithTheDaysToPayday() {
        val model = widgetModel(available(150_000), today, hidden = false, numbering = NumberingStyle.Indian)
        assertEquals(
            WidgetModel.Available(amount = "₹1,50,000", hidden = false, daysToPayday = 9, mood = WidgetMood.Happy),
            model,
        )
        val international =
            widgetModel(available(150_000), today, hidden = false, numbering = NumberingStyle.International)
        assertEquals("₹150,000", (international as WidgetModel.Available).amount)
    }

    /** Nothing of the amount reaches the widget: no digit, no sign, and the face can't tell either. */
    @Test
    fun aHiddenAmountIsMaskedAndTheMoodGoesIdle() {
        listOf(1_480L, 0L, -250L).forEach { major ->
            val model = widgetModel(available(major), today, hidden = true, numbering = NumberingStyle.Indian)
            model as WidgetModel.Available
            assertEquals("₹ ••••", model.amount)
            assertTrue(model.hidden)
            assertFalse(model.amount.any { it.isDigit() })
            assertEquals(WidgetMood.Idle, model.mood)
        }
    }

    @Test
    fun moodFollowsWhatIsLeftToSpend() {
        assertEquals(WidgetMood.Happy, widgetModel(available(1), today, false, NumberingStyle.Indian).mood)
        assertEquals(WidgetMood.Concerned, widgetModel(available(0), today, false, NumberingStyle.Indian).mood)
        assertEquals(WidgetMood.Concerned, widgetModel(available(-40), today, false, NumberingStyle.Indian).mood)
    }

    @Test
    fun paydayTodayIsZeroDaysAndAnUnknownPaydayIsLeftOut() {
        val onPayday = widgetModel(available(10, payday = today), today, false, NumberingStyle.Indian)
        assertEquals(0, (onPayday as WidgetModel.Available).daysToPayday)
        val unknown = widgetModel(available(10, payday = null), today, false, NumberingStyle.Indian)
        assertEquals(null, (unknown as WidgetModel.Available).daysToPayday)
    }

    /** App lock beats every option: the widget sits outside the lock, so it shows no money at all. */
    @Test
    fun withAppLockOnItIsLockedWhateverTheOptionSays() {
        HideAmounts.entries.forEach { option ->
            listOf(false, true).forEach { onLockScreen ->
                val inputs = WidgetInputs(
                    safeToSpend = null,
                    privacyMode = false,
                    numbering = NumberingStyle.Indian,
                    hideAmounts = option,
                )
                val model = widgetModel(inputs, today, onLockScreen) { NumberingStyle.International }
                assertEquals(WidgetModel.Locked, model)
                assertEquals(WidgetMood.Idle, model.mood)
            }
        }
    }

    @Test
    fun withAppLockOffTheOptionDecides() {
        val inputs = WidgetInputs(
            safeToSpend = available(1_480),
            privacyMode = false,
            numbering = null,
            hideAmounts = HideAmounts.WhenLocked,
        )
        val home = widgetModel(inputs, today, onLockScreen = false) { NumberingStyle.International }
        assertEquals("₹1,480", (home as WidgetModel.Available).amount)
        val keyguard = widgetModel(inputs, today, onLockScreen = true) { NumberingStyle.International }
        assertTrue((keyguard as WidgetModel.Available).hidden)
    }

    @Test
    fun notWorkedOutYetShowsNoAmount() {
        assertEquals(
            WidgetModel.NotAvailable,
            widgetModel(SafeToSpend.NotAvailableYet, today, hidden = false, numbering = NumberingStyle.Indian),
        )
    }

    @Test
    fun amountsWithNoExchangeRateShowNoAmount() {
        val incomplete = SafeToSpend.Incomplete(balances = listOf(rupees(1_15_600)), dues = emptyList())
        assertEquals(
            WidgetModel.NotAvailable,
            widgetModel(incomplete, today, hidden = false, numbering = NumberingStyle.Indian),
        )
    }
}

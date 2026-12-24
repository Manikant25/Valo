package com.manikant.valo.feature.widgets.impl

import android.app.Application
import android.content.Intent
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.testing.unit.GlanceAppWidgetUnitTest
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasContentDescriptionEqualTo
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.manikant.valo.feature.widgets.impl.glance.SafeToSpendWidgetContent
import com.manikant.valo.feature.widgets.impl.glance.WidgetModel
import com.manikant.valo.feature.widgets.impl.glance.WidgetMood
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * W-01's layout, rendered by Glance's unit-test host on the JVM (Robolectric).
 * Glance's `hasText` matches a substring.
 */
@Config(application = Application::class)
@RunWith(AndroidJUnit4::class)
class SafeToSpendWidgetContentTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun render(model: WidgetModel, checks: GlanceAppWidgetUnitTest.() -> Unit) = runGlanceAppWidgetUnitTest {
        setAppWidgetSize(DpSize(250.dp, 110.dp))
        setContext(context)
        provideComposable { SafeToSpendWidgetContent(model = model, onOpen = actionStartActivity(Intent())) }
        checks()
    }

    @Test
    fun showsTheAmountTheDaysToPaydayAndAHappyValo() = render(
        WidgetModel.Available(amount = "₹1,480", hidden = false, daysToPayday = 9, mood = WidgetMood.Happy),
    ) {
        onNode(hasText("Safe to spend today")).assertExists()
        onNode(hasText("₹1,480")).assertExists()
        onNode(hasText("Payday in 9 days")).assertExists()
        onNode(hasContentDescriptionEqualTo("Valo, smiling")).assertExists()
    }

    @Test
    fun aHiddenAmountShowsOnlyTheMask() = render(
        WidgetModel.Available(amount = "₹ ••••", hidden = true, daysToPayday = 1, mood = WidgetMood.Idle),
    ) {
        onNode(hasText("₹ ••••")).assertExists()
        onNode(hasContentDescriptionEqualTo("Amount hidden")).assertExists()
        onNode(hasText("Payday in 1 day")).assertExists()
        onNode(hasContentDescriptionEqualTo("Valo")).assertExists()
    }

    @Test
    fun paydayTodaySaysSo() = render(
        WidgetModel.Available(amount = "₹0", hidden = false, daysToPayday = 0, mood = WidgetMood.Concerned),
    ) {
        onNode(hasText("Payday today")).assertExists()
        onNode(hasContentDescriptionEqualTo("Valo, a little concerned")).assertExists()
    }

    @Test
    fun withAppLockOnItOnlyOffersToOpenValo() = render(WidgetModel.Locked) {
        onNode(hasText("Open Valo to see it")).assertExists()
        onNode(hasText("Hidden while app lock is on")).assertExists()
        onNode(hasText("₹")).assertDoesNotExist()
        onNode(hasText("Payday")).assertDoesNotExist()
        onNode(hasContentDescriptionEqualTo("Valo")).assertExists()
    }

    @Test
    fun withoutANumberItSaysSoInsteadOfGuessing() = render(WidgetModel.NotAvailable) {
        onNode(hasText("Not worked out yet")).assertExists()
        onNode(hasText("Open Valo to see why")).assertExists()
        onNode(hasText("₹")).assertDoesNotExist()
    }
}

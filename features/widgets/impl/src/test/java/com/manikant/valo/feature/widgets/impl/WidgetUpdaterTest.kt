package com.manikant.valo.feature.widgets.impl

import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.feature.widgets.impl.glance.WidgetInputs
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetUpdaterTest {

    private val inputs = MutableStateFlow(
        WidgetInputs(
            SafeToSpend.NotAvailableYet,
            privacyMode = false,
            numbering = null,
            hideAmounts = HideAmounts.WhenLocked,
        ),
    )
    private var redraws = 0

    private fun TestScope.updater(hasWidgets: Boolean) = FlowWidgetUpdater(
        inputs = inputs,
        hasWidgets = { hasWidgets },
        redraw = { redraws++ },
        scope = backgroundScope,
    )

    @Test
    fun withAWidgetEveryChangeRedrawsButNotTheFirstValue() = runTest(UnconfinedTestDispatcher()) {
        val updater = updater(hasWidgets = true)
        updater.start()
        updater.start()
        runCurrent()
        assertEquals(0, redraws)

        inputs.value = inputs.value.copy(privacyMode = true)
        runCurrent()
        assertEquals(1, redraws)

        inputs.value = inputs.value.copy(hideAmounts = HideAmounts.Always)
        runCurrent()
        assertEquals("one watcher however often it is started", 2, redraws)
    }

    @Test
    fun withoutAWidgetNothingIsWatched() = runTest(UnconfinedTestDispatcher()) {
        updater(hasWidgets = false).start()
        inputs.value = inputs.value.copy(privacyMode = true)
        runCurrent()
        assertEquals(0, redraws)
    }
}

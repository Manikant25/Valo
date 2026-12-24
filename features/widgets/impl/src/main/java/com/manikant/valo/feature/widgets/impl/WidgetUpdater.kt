package com.manikant.valo.feature.widgets.impl

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import com.manikant.valo.feature.widgets.impl.glance.SafeToSpendWidget
import com.manikant.valo.feature.widgets.impl.glance.WidgetInputs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Redraws the widget when what it shows changes (the ledger's safe-to-spend, privacy mode, app lock,
 * the numbering or the widget's own option), for as long as the process lives. It costs nothing
 * without a widget: [start] then returns without watching anything, and the widget starts it
 * when one is added.
 */
interface WidgetUpdater {
    /** Starts watching, once per process; safe to call from every launch and every widget update. */
    fun start()

    /** Redraws at once, such as after the user changes the widget's option. */
    suspend fun redrawNow()
}

internal class FlowWidgetUpdater(
    private val inputs: Flow<WidgetInputs>,
    private val hasWidgets: suspend () -> Boolean,
    private val redraw: suspend () -> Unit,
    private val scope: CoroutineScope,
) : WidgetUpdater {
    private val started = AtomicBoolean(false)

    override fun start() {
        if (started.get()) return
        scope.launch {
            if (!hasWidgets() || !started.compareAndSet(false, true)) return@launch
            // The first value is what the widget already shows.
            inputs.drop(1).collect { redraw() }
        }
    }

    override suspend fun redrawNow() = redraw()

    companion object {
        /** Watches [inputs] for the placed [SafeToSpendWidget]s and redraws them with Glance. */
        fun create(context: Context, inputs: Flow<WidgetInputs>, scope: CoroutineScope) = FlowWidgetUpdater(
            inputs = inputs,
            hasWidgets = {
                GlanceAppWidgetManager(context).getGlanceIds(SafeToSpendWidget::class.java).isNotEmpty()
            },
            redraw = { SafeToSpendWidget().updateAll(context) },
            scope = scope,
        )
    }
}

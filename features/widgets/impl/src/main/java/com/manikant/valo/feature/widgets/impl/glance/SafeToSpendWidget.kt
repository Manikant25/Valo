package com.manikant.valo.feature.widgets.impl.glance

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.glance.GlanceId
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import com.manikant.valo.feature.widgets.impl.WidgetUpdater
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * W-01, the safe-to-spend widget (Glance). Everything it shows comes from the on-device ledger
 * through [WidgetInputsSource]; nothing is stored by the widget itself (no Glance state), so the
 * only copy of a drawn amount is the host's last drawing, which the next redraw replaces. While the
 * widget's session runs it follows the inputs live; after that, [WidgetUpdater] asks for a redraw
 * whenever the ledger, privacy mode, app lock or the widget's option changes, and the system
 * refreshes it a few times a day so the days to payday roll over. Turning app lock on therefore
 * replaces a drawn amount with "Open Valo" at once.
 */
class SafeToSpendWidget :
    GlanceAppWidget(),
    KoinComponent {

    private val inputs: WidgetInputsSource by inject()
    private val updater: WidgetUpdater by inject()

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        updater.start()
        val first = inputs.current()
        val open = actionStartActivity(homeIntent(context))
        provideContent {
            val latest by inputs.inputs.collectAsState(first)
            GlanceTheme {
                SafeToSpendWidgetContent(model = inputs.model(latest, onLockScreen()), onOpen = open)
            }
        }
    }
}

/** Glance's broadcast receiver for [SafeToSpendWidget], declared in this module's manifest. */
class SafeToSpendWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SafeToSpendWidget()
}

/** True when the host is the lock screen (a keyguard widget), where amounts hide by default. */
@Composable
private fun onLockScreen(): Boolean {
    val category = LocalAppWidgetOptions.current.getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, -1)
    return category == AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD
}

/**
 * Opens Home (H-01): the app's own launcher activity with Home's `valo://home` address, which the
 * app resolves through its deep-link table. The intent names the activity, so no other app can
 * answer it; a running Valo gets it in `onNewIntent` and switches to Home.
 */
internal fun homeIntent(context: Context): Intent {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()
    return launch
        .setAction(Intent.ACTION_VIEW)
        .setData(HOME_ADDRESS.toUri())
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

/** Home's address in the app's deep-link table. */
internal const val HOME_ADDRESS = "valo://home"

package com.manikant.valo.feature.widgets.impl

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.manikant.valo.core.datastore.AppPreferencesRepository
import com.manikant.valo.core.datastore.ThemePreference
import com.manikant.valo.core.datastore.theme
import com.manikant.valo.core.designsystem.theme.ThemeMode
import com.manikant.valo.core.designsystem.theme.ValoTheme
import org.koin.android.ext.android.inject

/**
 * The widget's options (W-01) opened from the home screen: the launcher's "widget settings" when
 * the widget is placed or later (Android 12+ makes it optional). It only shows the hide-amounts
 * choice, never an amount, so it opens without the app lock.
 */
class WidgetSettingsActivity : ComponentActivity() {

    private val preferences: AppPreferencesRepository by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Placing the widget succeeds whether or not the user changes anything here.
        val widgetId = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))

        enableEdgeToEdge()
        setContent {
            val theme by preferences.theme.collectAsStateWithLifecycle(initialValue = ThemePreference.System)
            ValoTheme(mode = theme.toThemeMode()) {
                WidgetOptions(onBack = ::finish)
            }
        }
    }
}

private fun ThemePreference.toThemeMode(): ThemeMode = when (this) {
    ThemePreference.System -> ThemeMode.System
    ThemePreference.Light -> ThemeMode.Light
    ThemePreference.Dark -> ThemeMode.Dark
}

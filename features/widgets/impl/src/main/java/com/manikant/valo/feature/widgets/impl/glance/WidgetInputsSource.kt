package com.manikant.valo.feature.widgets.impl.glance

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.feature.widgets.impl.WidgetSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/**
 * The widget's inputs, all read on the device: safe-to-spend from the ledger (the same source Home
 * reads), and the privacy mode, numbering and hide-amounts option from preferences. While app lock
 * is on the ledger isn't read at all (the widget shows "Open Valo" instead).
 */
internal interface WidgetInputsSource {
    val inputs: Flow<WidgetInputs>

    /** The inputs as they are now. */
    suspend fun current(): WidgetInputs

    /** What to draw for [inputs] on a home screen, or on the lock screen when [onLockScreen]. */
    fun model(inputs: WidgetInputs, onLockScreen: Boolean): WidgetModel
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class DefaultWidgetInputsSource(
    safeToSpend: SafeToSpendSource,
    /** The app's preferences (`AppPreferencesRepository.preferences`). */
    preferences: Flow<AppPreferences>,
    settings: WidgetSettingsRepository,
    private val clock: Clock,
    private val timeZone: () -> TimeZone,
    private val localeNumbering: () -> NumberingStyle,
) : WidgetInputsSource {

    /**
     * Safe-to-spend, or `null` while app lock is on. Turning app lock on stops reading the ledger;
     * turning it off starts again, and only a change of app lock does, so a change to any other
     * preference keeps the number on screen.
     */
    private val ledger: Flow<SafeToSpend?> = preferences
        .map { it.appLock.enabled }
        .distinctUntilChanged()
        .flatMapLatest { appLockOn ->
            if (appLockOn) {
                flowOf(null)
            } else {
                // Safe-to-spend waits for the ledger to be read; the widget says "not worked out yet" meanwhile.
                safeToSpend.safeToSpend.onStart { emit(SafeToSpend.NotAvailableYet) }
            }
        }

    override val inputs: Flow<WidgetInputs> = combine(
        ledger,
        preferences,
        settings.hideAmounts,
    ) { safe, prefs, hide ->
        WidgetInputs(
            safeToSpend = safe,
            privacyMode = prefs.privacyMode,
            numbering = prefs.numberingStyle,
            hideAmounts = hide,
        )
    }.distinctUntilChanged()

    /**
     * The first value past the "not worked out yet" placeholder, unless the ledger takes longer
     * than [FIRST_VALUE_MILLIS] to answer (the widget then follows it live). With app lock on there
     * is no placeholder: the first value is the answer.
     */
    override suspend fun current(): WidgetInputs {
        var latest: WidgetInputs? = null
        withTimeoutOrNull(FIRST_VALUE_MILLIS) {
            var seen = 0
            inputs
                .transformWhile { value ->
                    emit(value)
                    ++seen < 2 && value.safeToSpend != null
                }
                .collect { latest = it }
        }
        return latest ?: inputs.first()
    }

    override fun model(inputs: WidgetInputs, onLockScreen: Boolean): WidgetModel = widgetModel(
        inputs = inputs,
        today = clock.todayIn(timeZone()),
        onLockScreen = onLockScreen,
        localeNumbering = localeNumbering,
    )
}

private const val FIRST_VALUE_MILLIS = 1_000L

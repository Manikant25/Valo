package com.manikant.valo.feature.widgets.impl.glance

import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.data.home.SafeToSpendSource
import com.manikant.valo.core.datastore.AppPreferences
import com.manikant.valo.feature.widgets.impl.WidgetSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock

/**
 * The widget's inputs, all read on the device: safe-to-spend from the ledger (the same source Home
 * reads), and the privacy mode, numbering and hide-amounts option from preferences.
 */
internal interface WidgetInputsSource {
    val inputs: Flow<WidgetInputs>

    /** The inputs as they are now. */
    suspend fun current(): WidgetInputs

    /** What to draw for [inputs] on a home screen, or on the lock screen when [onLockScreen]. */
    fun model(inputs: WidgetInputs, onLockScreen: Boolean): WidgetModel
}

internal class DefaultWidgetInputsSource(
    safeToSpend: SafeToSpendSource,
    /** The app's preferences (`AppPreferencesRepository.preferences`). */
    preferences: Flow<AppPreferences>,
    settings: WidgetSettingsRepository,
    private val clock: Clock,
    private val timeZone: () -> TimeZone,
    private val localeNumbering: () -> NumberingStyle,
) : WidgetInputsSource {

    override val inputs: Flow<WidgetInputs> = combine(
        // Safe-to-spend waits for the ledger to be read; the widget says "not worked out yet" meanwhile.
        safeToSpend.safeToSpend.onStart { emit(SafeToSpend.NotAvailableYet) },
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
     * The first value past the "not worked out yet" placeholder, unless
     * the ledger takes longer than [FIRST_VALUE_MILLIS] to answer (the widget then follows it live).
     */
    override suspend fun current(): WidgetInputs =
        withTimeoutOrNull(FIRST_VALUE_MILLIS) { inputs.drop(1).first() } ?: inputs.first()

    override fun model(inputs: WidgetInputs, onLockScreen: Boolean): WidgetModel = widgetModel(
        safeToSpend = inputs.safeToSpend,
        today = clock.todayIn(timeZone()),
        hidden = amountsHidden(inputs.privacyMode, inputs.hideAmounts, onLockScreen),
        numbering = inputs.numbering ?: localeNumbering(),
    )
}

private const val FIRST_VALUE_MILLIS = 1_000L

package com.manikant.valo.feature.widgets.impl.glance

import com.manikant.valo.core.common.money.MoneyFormat
import com.manikant.valo.core.common.money.NumberingStyle
import com.manikant.valo.core.data.home.SafeToSpend
import com.manikant.valo.core.designsystem.component.maskedAmount
import com.manikant.valo.feature.widgets.impl.HideAmounts
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/**
 * What the widget's inputs are when it draws: safe-to-spend from the on-device ledger, the app's
 * privacy mode and numbering, and the widget's own [HideAmounts] option.
 */
internal data class WidgetInputs(
    /**
     * `null` while app lock is on: the widget then doesn't read the ledger at all, so no amount is
     * held in memory for a widget that can't show it.
     */
    val safeToSpend: SafeToSpend?,
    val privacyMode: Boolean,
    /** `null` until the user picks one: the widget then follows the device locale, like the app. */
    val numbering: NumberingStyle?,
    val hideAmounts: HideAmounts,
)

/** Valo's face on the widget: it follows the data (APP_SPEC §1), never anything else. */
internal enum class WidgetMood {
    /** Nothing to say yet, or amounts are hidden: the plain coin. */
    Idle,

    /** There is money to spend today. */
    Happy,

    /** Nothing left to spend today: soft brows, never a frown. */
    Concerned,
}

/** Everything the widget draws, already decided; the layout only places it. */
internal sealed interface WidgetModel {
    val mood: WidgetMood

    /** The engine can't work safe-to-spend out yet (no payday, no bank balance, or still loading). */
    data object NotAvailable : WidgetModel {
        override val mood = WidgetMood.Idle
    }

    /**
     * App lock is on: the widget says "Open Valo" and shows nothing of the money (no amount, mask or
     * payday), whatever the hide-amounts option says, because the widget sits outside the lock.
     */
    data object Locked : WidgetModel {
        override val mood = WidgetMood.Idle
    }

    data class Available(
        /** The formatted amount, or the masked "₹ ••••" when [hidden]. */
        val amount: String,
        val hidden: Boolean,
        /** Days from today to the next payday (0 on payday); `null` when no payday was detected. */
        val daysToPayday: Int?,
        override val mood: WidgetMood,
    ) : WidgetModel
}

/**
 * Whether amounts are hidden: always in privacy mode, otherwise as the widget's option says, where
 * [onLockScreen] is true when the widget sits on the lock screen (a keyguard host).
 */
internal fun amountsHidden(privacyMode: Boolean, option: HideAmounts, onLockScreen: Boolean): Boolean = privacyMode ||
    when (option) {
        HideAmounts.Always -> true
        HideAmounts.WhenLocked -> onLockScreen
        HideAmounts.Never -> false
    }

/**
 * What to draw for [inputs]: [WidgetModel.Locked] while app lock is on, otherwise [widgetModel].
 * [onLockScreen] is true when the widget sits on the lock screen (a keyguard host).
 */
internal fun widgetModel(
    inputs: WidgetInputs,
    today: LocalDate,
    onLockScreen: Boolean,
    localeNumbering: () -> NumberingStyle,
): WidgetModel {
    val safeToSpend = inputs.safeToSpend ?: return WidgetModel.Locked
    return widgetModel(
        safeToSpend = safeToSpend,
        today = today,
        hidden = amountsHidden(inputs.privacyMode, inputs.hideAmounts, onLockScreen),
        numbering = inputs.numbering ?: localeNumbering(),
    )
}

/**
 * Works out what to draw. A hidden amount is never formatted, so the drawn widget holds no digits
 * of it, and Valo's face goes back to idle so the mood can't tell whether money is left either.
 */
internal fun widgetModel(
    safeToSpend: SafeToSpend,
    today: LocalDate,
    hidden: Boolean,
    numbering: NumberingStyle,
): WidgetModel = when (safeToSpend) {
    // Amounts with no exchange rate: Home shows what is missing; the widget shows no number.
    SafeToSpend.NotAvailableYet, is SafeToSpend.Incomplete -> WidgetModel.NotAvailable

    is SafeToSpend.Available -> {
        val amount = safeToSpend.today
        WidgetModel.Available(
            amount = if (hidden) maskedAmount(amount.currency.symbol) else MoneyFormat.format(amount, numbering),
            hidden = hidden,
            daysToPayday = safeToSpend.payday?.let { today.daysUntil(it).coerceAtLeast(0) },
            mood = when {
                hidden -> WidgetMood.Idle
                amount.isNegative || amount.isZero -> WidgetMood.Concerned
                else -> WidgetMood.Happy
            },
        )
    }
}

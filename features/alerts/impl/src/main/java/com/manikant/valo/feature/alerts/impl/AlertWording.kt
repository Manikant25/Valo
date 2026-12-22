package com.manikant.valo.feature.alerts.impl

import android.content.res.Resources
import androidx.annotation.StringRes
import com.manikant.valo.core.common.money.Money
import com.manikant.valo.feature.alerts.impl.engine.Alert
import com.manikant.valo.feature.alerts.impl.engine.DueAlert
import com.manikant.valo.feature.alerts.impl.engine.PaceAlert
import com.manikant.valo.feature.alerts.impl.engine.RefundAlert
import com.manikant.valo.feature.alerts.impl.engine.ScamAlert
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * An alert in words: a [title] and a [detail] without amounts (the inbox shows [amount] apart, so
 * privacy mode can mask it), and the notification's text with the amount in it ([body]).
 */
data class AlertWords(val title: String, val detail: String, val amount: Money?, val body: String)

/** Words alerts from the app's strings; [format] writes an amount in the user's numbering. */
class AlertWording(private val resources: Resources, private val format: (Money) -> String) {

    private val dates = DateTimeFormatter.ofPattern("d MMM", resources.configuration.locales[0] ?: Locale.ROOT)

    fun words(alert: Alert): AlertWords = when (alert) {
        is PaceAlert -> AlertWords(
            title = resources.getString(R.string.alert_pace_title, categoryName(alert.category)),
            detail = resources.getString(R.string.alert_pace_detail),
            amount = alert.over,
            body = resources.getString(R.string.alert_pace_body, format(alert.over)),
        )

        is DueAlert -> {
            val detail = resources.getString(R.string.alert_due_detail, date(alert.dueDate))
            AlertWords(
                title = when (alert.daysLeft) {
                    0 -> resources.getString(R.string.alert_due_title_today, alert.label)

                    1 -> resources.getString(R.string.alert_due_title_tomorrow, alert.label)

                    else -> resources.getQuantityString(
                        R.plurals.alert_due_title_days,
                        alert.daysLeft,
                        alert.label,
                        alert.daysLeft,
                    )
                },
                detail = detail,
                amount = alert.amount,
                body = withAmount(detail, alert.amount),
            )
        }

        is RefundAlert -> {
            val payee = alert.payee
            val detail = if (payee != null) {
                resources.getQuantityString(
                    R.plurals.alert_refund_detail,
                    alert.daysWaiting,
                    payee,
                    date(alert.failedOn),
                    alert.daysWaiting,
                )
            } else {
                resources.getQuantityString(
                    R.plurals.alert_refund_detail_no_payee,
                    alert.daysWaiting,
                    date(alert.failedOn),
                    alert.daysWaiting,
                )
            }
            AlertWords(
                title = resources.getString(R.string.alert_refund_title),
                detail = detail,
                amount = alert.amount,
                body = withAmount(detail, alert.amount),
            )
        }

        is ScamAlert -> AlertWords(
            title = resources.getString(R.string.scam_warning_title),
            detail = resources.getString(R.string.scam_warning_from, alert.sender),
            amount = null,
            body = resources.getString(R.string.scam_warning_from, alert.sender) + ". " +
                resources.getString(R.string.scam_warning_notification),
        )
    }

    private fun withAmount(detail: String, amount: Money) =
        resources.getString(R.string.alert_body_with_amount, detail, format(amount))

    private fun date(date: LocalDate): String = dates.format(date.toJavaLocalDate())

    companion object {
        /** A category id in words ("food_delivery" → "Food delivery"). */
        fun categoryName(id: String): String = id.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }

        /** Why a scam rule fired, as fixed reviewed text; an unknown or pack-only rule gets the general reason. */
        @StringRes
        fun scamReason(rule: String): Int = SCAM_REASONS[rule] ?: R.string.scam_reason_other

        private val SCAM_REASONS = mapOf(
            "scam-kyc" to R.string.scam_reason_kyc,
            "scam-prize" to R.string.scam_reason_prize,
            "scam-wrong-credit" to R.string.scam_reason_wrong_credit,
            "scam-disconnection" to R.string.scam_reason_disconnection,
            "scam-parcel" to R.string.scam_reason_parcel,
            "scam-task-job" to R.string.scam_reason_task_job,
            "scam-sim" to R.string.scam_reason_sim,
            "scam-pin-to-receive" to R.string.scam_reason_pin_to_receive,
            "scam-reward-points" to R.string.scam_reason_reward_points,
            "scam-investment" to R.string.scam_reason_investment,
            "scam-refund-link" to R.string.scam_reason_refund_link,
            "scam-arrest" to R.string.scam_reason_arrest,
            "scam-install" to R.string.scam_reason_install,
            "scam-remote-access" to R.string.scam_reason_remote_access,
            "scam-share-secret" to R.string.scam_reason_share_secret,
            "scam-phone-sender" to R.string.scam_reason_phone_sender,
        )
    }
}

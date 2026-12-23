package com.manikant.valo.feature.alerts.impl.engine

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.domain.engines.DueKind
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/** The kinds of nudge Valo sends (APP_SPEC §9 channels), each with its own opt-in. */
enum class AlertKind {
    /** A category is spending faster than usual. */
    PACE,

    /** A bill or recurring payment is due within three days. */
    DUE,

    /** A failed payment whose refund hasn't been seen after five days. */
    REFUND,

    /** A live message matched a scam pattern. */
    SCAM,
}

/**
 * One nudge in the Alerts inbox (N-01). Worked out from the ledger and the live messages each
 * time, so it carries numbers, never words: the screens and the notifier word it.
 */
sealed interface Alert {
    /** Stable across runs: the inbox remembers read and dismissed alerts by it. */
    val id: String

    /**
     * The ids this alert had under its merchant's former ids (#148): printings that joined two
     * merchants keep the first one's id, so an alert about the other one was read or dismissed
     * under another id.
     */
    val formerIds: List<String> get() = emptyList()

    val kind: AlertKind

    /** When the alert came about; the inbox lists the newest first. */
    val at: Instant
}

/** Whether [ids] hold this alert, under its id or a [Alert.formerIds] one. */
fun Alert.isIn(ids: Collection<String>): Boolean = id in ids || formerIds.any { it in ids }

/** [category] has spent [spent] so far this month, more than its [usual] by the same day of the month. */
data class PaceAlert(
    override val id: String,
    override val at: Instant,
    val day: LocalDate,
    val category: String,
    val spent: Money,
    val usual: Money,
) : Alert {
    override val kind: AlertKind get() = AlertKind.PACE

    /** How far above the usual pace the category is. */
    val over: Money get() = spent - usual
}

/** [amount] is still to pay on [label] by [dueDate], [daysLeft] days from today. */
data class DueAlert(
    override val id: String,
    override val at: Instant,
    val label: String,
    val dueKind: DueKind,
    val dueDate: LocalDate,
    val amount: Money,
    val daysLeft: Int,
    override val formerIds: List<String> = emptyList(),
) : Alert {
    override val kind: AlertKind get() = AlertKind.DUE
}

/** A payment of [amount] to [payee] failed on [failedOn] and no refund has been seen in [daysWaiting] days. */
data class RefundAlert(
    override val id: String,
    override val at: Instant,
    val transactionId: String,
    val payee: String?,
    val amount: Money,
    val failedOn: LocalDate,
    val daysWaiting: Int,
) : Alert {
    override val kind: AlertKind get() = AlertKind.REFUND
}

/** A live message from [sender] matched scam rule [rule] (the shared ScamDetector's rule names). */
data class ScamAlert(
    override val id: String,
    override val at: Instant,
    val rule: String,
    val sender: String,
    val source: SourceType,
) : Alert {
    override val kind: AlertKind get() = AlertKind.SCAM
}

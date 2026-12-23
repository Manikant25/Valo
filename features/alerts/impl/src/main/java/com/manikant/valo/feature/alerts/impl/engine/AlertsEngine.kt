package com.manikant.valo.feature.alerts.impl.engine

import com.manikant.valo.core.common.money.Money
import com.manikant.valo.core.data.pipeline.LedgerView
import com.manikant.valo.core.data.pipeline.MessageOrigin
import com.manikant.valo.core.data.pipeline.MessageTrace
import com.manikant.valo.core.model.MessageClass
import com.manikant.valo.domain.engines.DateRange
import com.manikant.valo.domain.engines.DueStatus
import com.manikant.valo.domain.engines.DuesEngine
import com.manikant.valo.domain.engines.LedgerSnapshot
import com.manikant.valo.domain.engines.MoneyWaitingEngine
import com.manikant.valo.domain.engines.SpendEngine
import com.manikant.valo.feature.alerts.api.AlertLaunch
import com.manikant.valo.feature.alerts.impl.store.ScamRecord
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlin.time.Instant

/**
 * Works out the Alerts inbox (N-01) from the ledger, as of [today]. Nothing is stored here: the
 * same ledger always gives the same alerts, with the same ids.
 *
 * - **Pace** ([pace]): on each of the last [PACE_DAYS] days, every category that spent that day
 *   and has now spent more than [PACE_PERCENT]% of its usual by the same day of the month. Usual
 *   is the mean of the same stretch (the 1st up to that day of the month) over the previous
 *   [PACE_MONTHS] months the ledger covers; at least [PACE_MIN_MONTHS] are needed, so a new
 *   ledger never cries wolf. At most one alert per category per day.
 * - **Dues** ([dues]): open bills and recurring payments due from today to [DUE_DAYS] days ahead
 *   ([DuesEngine]), paid ones left out.
 * - **Refunds** ([refunds]): failed payments with no refund after more than [REFUND_DAYS] days
 *   ([MoneyWaitingEngine]).
 * - **Scams** ([liveScams]): live messages the ingest pipeline classified as scams, by the shared
 *   ScamDetector's rules (no rules of its own here).
 */
class AlertsEngine {

    /** Every alert as of [today], plus the scams in [scams]; unsorted. */
    fun alerts(ledger: LedgerView, today: LocalDate, scams: List<ScamRecord>): List<Alert> =
        pace(ledger.snapshot, today) + dues(ledger.snapshot, today, ledger.merchantAliases) + refunds(ledger, today) +
            scams.distinctBy { it.id }.map { it.toAlert() }

    fun pace(snapshot: LedgerSnapshot, today: LocalDate): List<PaceAlert> {
        val engine = SpendEngine(snapshot)
        val first = snapshot.transactions.minOfOrNull { snapshot.dateOf(it) } ?: return emptyList()
        return (0 until PACE_DAYS).map { today.minus(it, DateTimeUnit.DAY) }.flatMap { day ->
            val spentThatDay = engine.spent(DateRange.day(day)).byCategory.filterValues { !it.isNegative && !it.isZero }
            if (spentThatDay.isEmpty()) return@flatMap emptyList()
            val months = previousMonths(day, first)
            if (months.size < PACE_MIN_MONTHS) return@flatMap emptyList()
            val soFar = engine.spent(DateRange(monthStart(day), day)).byCategory
            val before = months.map { engine.spent(it).byCategory }
            spentThatDay.keys.mapNotNull { category ->
                val spent = soFar[category] ?: return@mapNotNull null
                val usual = mean(before.map { it[category] ?: Money.zero(spent.currency) }, spent)
                PaceAlert(
                    id = "pace:$category:$day",
                    at = lastSpend(snapshot, engine, day, category) ?: day.at(snapshot, NOON),
                    day = day,
                    category = category,
                    spent = spent,
                    usual = usual,
                ).takeIf { usual.minor > 0 && spent.minor * HUNDRED > usual.minor * PACE_PERCENT }
            }
        }
    }

    /**
     * Each due's alert is known by its payee's merchant id; [merchantAliases] (former id → id now)
     * gives the ids it had under the payee's former ids.
     */
    fun dues(
        snapshot: LedgerSnapshot,
        today: LocalDate,
        merchantAliases: Map<String, String> = emptyMap(),
    ): List<DueAlert> {
        val formerIds = merchantAliases.entries.groupBy({ it.value }, { it.key })
        return DuesEngine(snapshot).upcoming(DateRange(today, today.plus(DUE_DAYS, DateTimeUnit.DAY)), today).dues
            .filter { it.status != DueStatus.PAID && !it.overdue && !it.amount.isZero }
            .map { due ->
                fun idFor(payee: String) = "due:${due.kind}:${due.instrumentId}:$payee:${due.date}"
                DueAlert(
                    id = idFor(due.payeeId ?: due.label),
                    formerIds = due.payeeId?.let(formerIds::get).orEmpty().sorted().map(::idFor),
                    at = due.date.minus(DUE_DAYS, DateTimeUnit.DAY).at(snapshot, MORNING),
                    label = due.label,
                    dueKind = due.kind,
                    dueDate = due.date,
                    amount = due.amount,
                    daysLeft = today.daysUntil(due.date),
                )
            }
    }

    fun refunds(ledger: LedgerView, today: LocalDate): List<RefundAlert> {
        val snapshot = ledger.snapshot
        return MoneyWaitingEngine(snapshot).pendingRefunds(today).items
            .filter { it.daysWaiting > REFUND_DAYS }
            .map { refund ->
                RefundAlert(
                    id = "refund:${refund.transactionId}",
                    at = refund.failedOn.plus(REFUND_DAYS + 1, DateTimeUnit.DAY).at(snapshot, MORNING),
                    transactionId = refund.transactionId,
                    payee = ledger.merchantNames[refund.transactionId] ?: refund.payeeName,
                    amount = refund.amount,
                    failedOn = refund.failedOn,
                    daysWaiting = refund.daysWaiting,
                )
            }
    }

    /**
     * The previous [PACE_MONTHS] months' stretches from the 1st up to [day]'s day of the month (or
     * the month's end), for the months the ledger fully covers: it began on or before their 1st.
     */
    private fun previousMonths(day: LocalDate, first: LocalDate): List<DateRange> = (1..PACE_MONTHS).map { back ->
        val start = monthStart(day).minus(back, DateTimeUnit.MONTH)
        val last = start.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)
        DateRange(start, LocalDate(start.year, start.month, minOf(day.day, last.day)))
    }.filter { first <= it.start }

    private fun lastSpend(snapshot: LedgerSnapshot, engine: SpendEngine, day: LocalDate, category: String): Instant? =
        snapshot.within(DateRange.day(day)).filter { engine.categoryOf(it) == category }.maxOfOrNull { it.occurredAt }

    private fun mean(amounts: List<Money>, like: Money): Money =
        Money(amounts.sumOf { it.minor } / amounts.size, like.currency)

    companion object {
        const val PACE_DAYS = 7
        const val PACE_MONTHS = 3
        const val PACE_MIN_MONTHS = 2

        /** A category is "above its usual pace" past this percentage of it. */
        const val PACE_PERCENT = 125
        const val DUE_DAYS = 3
        const val REFUND_DAYS = 5

        private const val HUNDRED = 100
        private val NOON = LocalTime(12, 0)
        private val MORNING = LocalTime(9, 0)

        /**
         * Live messages the pipeline classified as scams, as records the inbox keeps. Inbox
         * backfills and generator personas are left out: only what arrives now is warned about.
         */
        fun liveScams(messages: List<MessageTrace>): List<ScamRecord> = messages
            .filter { it.origin == MessageOrigin.LIVE && it.messageClass == MessageClass.SCAM }
            .map { trace ->
                ScamRecord(
                    id = AlertLaunch.SCAM_PREFIX + trace.message.id,
                    rule = trace.classification?.rule.orEmpty(),
                    sender = trace.message.sender,
                    source = trace.message.sourceType,
                    receivedAtMillis = trace.message.receivedAt.toEpochMilliseconds(),
                )
            }
            .distinctBy { it.id }

        private fun monthStart(day: LocalDate) = LocalDate(day.year, day.month, 1)

        private fun LocalDate.at(snapshot: LedgerSnapshot, time: LocalTime): Instant =
            atTime(time).toInstant(snapshot.zone)
    }
}

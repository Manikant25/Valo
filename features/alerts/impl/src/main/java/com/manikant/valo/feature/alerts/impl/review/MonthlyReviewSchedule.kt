package com.manikant.valo.feature.alerts.impl.review

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * When the monthly review notifies (APP_SPEC H-04, §9): on the 1st of each month at [HOUR] in the
 * user's time zone, about the month just ended. Work on a phone can run late (Doze, a phone that
 * was off), so the review of a month may still go out up to the [LAST_DAY]rd, once; after that it
 * waits for the next month. The zone is read at each run, so travelling moves the time with the
 * user.
 */
object MonthlyReviewSchedule {

    /** The hour of the 1st the review goes out: the morning, like the other reminders. */
    const val HOUR = 9

    /** The last day of the month a late run may still post the review. */
    const val LAST_DAY = 3

    /** The next 1st of a month at [HOUR] in [zone], after [now]. */
    fun nextRun(now: Instant, zone: TimeZone): Instant {
        val today = now.toLocalDateTime(zone).date
        val thisMonth = LocalDate(today.year, today.month, 1).atTime(LocalTime(HOUR, 0)).toInstant(zone)
        return if (thisMonth > now) {
            thisMonth
        } else {
            LocalDate(today.year, today.month, 1).plus(1, DateTimeUnit.MONTH).atTime(LocalTime(HOUR, 0)).toInstant(zone)
        }
    }

    /**
     * The first day of the month to review at [now], or `null` when nothing is due: before [HOUR]
     * on the 1st, after the [LAST_DAY]rd, or when that month went out already ([lastNotified],
     * an ISO month such as `2026-11`).
     */
    fun dueMonth(now: Instant, zone: TimeZone, lastNotified: String?): LocalDate? {
        val local = now.toLocalDateTime(zone)
        val today = local.date
        val tooEarly = today.day == 1 && local.hour < HOUR
        if (today.day > LAST_DAY || tooEarly) return null
        val month = LocalDate(today.year, today.month, 1).minus(1, DateTimeUnit.MONTH)
        return month.takeIf { isoMonth(it) != lastNotified }
    }

    /**
     * When quiet hours that hold [now] end, in [zone]: the next time of day [quietUntil] (minutes
     * after midnight) after [now].
     */
    fun quietEnd(now: Instant, zone: TimeZone, quietUntil: Int): Instant {
        val today = now.toLocalDateTime(zone).date
        val time = LocalTime(quietUntil / MINUTES_PER_HOUR, quietUntil % MINUTES_PER_HOUR)
        val end = today.atTime(time).toInstant(zone)
        return if (end > now) end else today.plus(1, DateTimeUnit.DAY).atTime(time).toInstant(zone)
    }

    private const val MINUTES_PER_HOUR = 60

    /** `2026-11` for any day of November 2026. */
    fun isoMonth(date: LocalDate): String = "${date.year}-${date.month.ordinal.plus(1).toString().padStart(2, '0')}"
}

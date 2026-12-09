package com.manikant.valo.capture.notifications

import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.rawMessage
import kotlin.time.Instant

/**
 * The parts of a posted notification Valo reads, copied out of the platform objects so the rules
 * below are plain Kotlin and unit-tested.
 */
internal class PostedNotification(
    val packageName: String,
    val title: String?,
    val text: String?,
    /** `BigTextStyle` text: the full message when the app expands it. */
    val bigText: String?,
    /** `InboxStyle` lines. */
    val lines: List<String>,
    /** `Notification.when`, the event time the app set; `0` when unset. */
    val whenMillis: Long,
    val postTimeMillis: Long,
    /** Group summaries repeat their children; ongoing notifications are progress or status, not alerts. */
    val isSummaryOrOngoing: Boolean,
)

/**
 * The [RawMessage] for an allowed notification, or `null` when it carries no alert text.
 *
 * Body: the title (often the bank or the amount) and the fullest text the notification has:
 * big text, else the inbox lines, else the short text. The time is the app's `when`, which stays
 * the same when the app updates or reposts the notification, so the id does too; the post time
 * is the fallback.
 */
internal fun PostedNotification.toRawMessage(): RawMessage? {
    if (isSummaryOrOngoing) return null
    val content = bigText?.takeIf { it.isNotBlank() }
        ?: lines.filter { it.isNotBlank() }.joinToString("\n").takeIf { it.isNotBlank() }
        ?: text?.takeIf { it.isNotBlank() }
    val body = listOfNotNull(title?.takeIf { it.isNotBlank() }?.trim(), content?.trim()).joinToString("\n")
    val time = if (whenMillis > 0) whenMillis else postTimeMillis
    return body.takeIf { content != null }?.let {
        rawMessage(SourceType.NOTIFICATION, packageName, it, Instant.fromEpochMilliseconds(time))
    }
}

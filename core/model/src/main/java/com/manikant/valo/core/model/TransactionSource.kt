package com.manikant.valo.core.model

import com.manikant.valo.core.common.digest.Sha256
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

/**
 * An automatic capture source: bank SMS (full build only) or bank and UPI app notifications.
 * It only reads; classifying, extracting and storing are the ingest pipeline's job.
 *
 * Contract for consumers (the ingest pipeline and `:core:data`):
 * - Every [RawMessage] has a stable [RawMessage.id] (see [RawMessageId]). The same message can be
 *   delivered more than once: seen live and again by a backfill, or replayed to a new collector.
 *   Consumers must deduplicate by id; a repeat is never a new transaction.
 * - Nothing here asks for permissions. Without access, [live] stays silent and [backfill]
 *   completes empty; [hasAccess] tells the UI which case it is in.
 * - Messages that are clearly personal (an SMS from a phone number) or from apps outside the
 *   allow-list never leave the source.
 */
interface TransactionSource {

    val sourceType: SourceType

    /**
     * Messages as they arrive, from the moment of collection on. Hot: never completes, and a
     * collector that starts late gets a small replay of the most recent messages (deduplicate by
     * id). Safe to collect from several places.
     */
    fun live(): Flow<RawMessage>

    /**
     * Messages already on the device, **newest first**, read lazily in pages so a collector can
     * stop at any point (`take`, cancellation) without the source reading the rest.
     *
     * @param newerThan only messages received strictly after this instant; `null` for all history.
     * @param olderThan only messages received strictly before this instant; `null` for up to now.
     *   Together they let an interrupted backfill resume below the oldest message it finished.
     *
     * Completes empty for sources without history (notifications) or without access. Runs on the
     * source's own IO dispatcher; collect from any thread.
     */
    fun backfill(newerThan: Instant? = null, olderThan: Instant? = null): Flow<RawMessage>

    /** `true` when the user has granted the access this source needs (permission or special access). */
    fun hasAccess(): Boolean

    /**
     * The Android runtime permissions [hasAccess] needs, for the screen that asks for them. Empty
     * when access is granted another way, such as notification access in system settings. Only
     * the source itself names them, so a build without the source carries no trace of them.
     */
    val requiredPermissions: List<String> get() = emptyList()
}

/**
 * Stable ids for [RawMessage]: the SHA-256 of the source type, sender, receive time (epoch
 * milliseconds) and body. Reading the same inbox twice gives the same ids, so re-imports and
 * live/backfill overlaps deduplicate. Fields are length-prefixed, so moving text between the
 * sender and the body can't produce the same input.
 *
 * The id is also the "hash" the raw-message rule keeps (PROJECT §6): it identifies the message
 * without storing its text.
 */
object RawMessageId {

    fun of(sourceType: SourceType, sender: String, receivedAt: Instant, body: String): String {
        val fields = listOf(sourceType.name, sender, receivedAt.toEpochMilliseconds().toString(), body)
        return Sha256.hex(fields.joinToString(separator = "") { "${it.length}:$it" })
    }
}

/** Builds a [RawMessage] whose id is [RawMessageId.of] its fields. Capture sources use only this. */
fun rawMessage(sourceType: SourceType, sender: String, body: String, receivedAt: Instant): RawMessage = RawMessage(
    id = RawMessageId.of(sourceType, sender, receivedAt, body),
    sourceType = sourceType,
    sender = sender,
    body = body,
    receivedAt = receivedAt,
)

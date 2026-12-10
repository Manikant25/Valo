package com.manikant.valo.core.model

import kotlin.time.Instant

/**
 * One message as a capture source saw it, before any parsing: an SMS, a bank or UPI app
 * notification, or shared text. Capture sources emit these; the ingest pipeline classifies and
 * extracts them.
 *
 * Only a hash of the text and the parsed fields are stored by default. The raw text is kept
 * only if the user opts in (PROJECT §6 rules).
 */
data class RawMessage(
    /**
     * Stable id: a hash of [sourceType], [sender], [receivedAt] and [body], so reading the inbox
     * again doesn't create duplicates.
     */
    val id: String,
    val sourceType: SourceType,
    /** SMS sender header (e.g. "CP-KSTRBK-T") or the notifying app's package name. */
    val sender: String,
    val body: String,
    val receivedAt: Instant,
)

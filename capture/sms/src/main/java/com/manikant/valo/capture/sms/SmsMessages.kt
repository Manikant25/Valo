package com.manikant.valo.capture.sms

import com.manikant.valo.core.model.RawMessage
import com.manikant.valo.core.model.SourceType
import com.manikant.valo.core.model.rawMessage
import kotlin.time.Instant

/** One inbox row, as read from the SMS provider. */
internal data class SmsRow(
    val id: Long,
    val address: String?,
    val body: String?,
    /** When this phone received it (`Telephony.Sms.DATE`). Paging runs on this column. */
    val dateMillis: Long,
    /** The service-centre timestamp (`Telephony.Sms.DATE_SENT`); `0` on providers that don't store it. */
    val dateSentMillis: Long,
)

/** One PDU part from an `SMS_RECEIVED` broadcast. */
internal data class SmsPart(val address: String?, val body: String?, val timestampMillis: Long)

/**
 * The [RawMessage] for an inbox row, or `null` for a personal or empty message.
 *
 * `receivedAt` is the service-centre timestamp, which the live receiver sees as the PDU timestamp
 * and the default SMS app stores as `date_sent`. Using it on both paths gives a message seen live
 * and later in a backfill the same id.
 */
internal fun SmsRow.toRawMessage(): RawMessage? =
    message(address, body, if (dateSentMillis > 0) dateSentMillis else dateMillis)

/**
 * Joins the parts of a multipart broadcast into whole messages, one per sender, the way the SMS
 * app stores them: bodies concatenated in order, the first part's timestamp.
 */
internal fun assembleParts(parts: List<SmsPart>): List<RawMessage> =
    parts.groupBy { it.address }.mapNotNull { (address, senderParts) ->
        message(address, senderParts.joinToString("") { it.body.orEmpty() }, senderParts.first().timestampMillis)
    }

private fun message(address: String?, body: String?, timeMillis: Long): RawMessage? {
    val sender = address?.trim().orEmpty()
    if (sender.isEmpty() || body.isNullOrBlank() || isPersonalSender(sender)) return null
    return rawMessage(SourceType.SMS, sender, body, Instant.fromEpochMilliseconds(timeMillis))
}

/**
 * `true` for a phone number: a person, never a bank. Banks, cards and wallets send from
 * alphanumeric headers (`VM-KSTRBK-S`) or short codes, so a message from a full phone number is a
 * personal chat and never leaves this module (APP_SPEC O-06).
 */
internal fun isPersonalSender(address: String): Boolean =
    PHONE_NUMBER.matches(address.filterNot { it == ' ' || it == '-' || it == '(' || it == ')' })

/** Ten or more digits, optionally after `+`: Indian mobiles are 10 digits, 12 or 13 with the country code. */
private val PHONE_NUMBER = Regex("^\\+?[0-9]{10,}$")

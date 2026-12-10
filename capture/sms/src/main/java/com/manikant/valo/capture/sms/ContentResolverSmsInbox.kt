package com.manikant.valo.capture.sms

import android.content.ContentResolver
import android.database.Cursor
import android.os.Bundle
import android.provider.Telephony

/**
 * [SmsInbox] over the SMS content provider (`content://sms/inbox`). Needs `READ_SMS`; without it
 * every page is empty.
 *
 * The limit is passed as `QUERY_ARG_LIMIT`, which some providers ignore, so the cursor is also
 * read only up to the limit and closed.
 */
internal class ContentResolverSmsInbox(private val contentResolver: ContentResolver) : SmsInbox {

    override fun page(newerThanMillis: Long?, before: InboxKey?, limit: Int): List<SmsRow> {
        val conditions = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (newerThanMillis != null) {
            conditions += "${Telephony.Sms.DATE} > ?"
            args += newerThanMillis.toString()
        }
        if (before != null) {
            conditions += "(${Telephony.Sms.DATE} < ? OR (${Telephony.Sms.DATE} = ? AND ${Telephony.Sms._ID} < ?))"
            args += listOf(before.dateMillis.toString(), before.dateMillis.toString(), before.id.toString())
        }
        val query = Bundle().apply {
            if (conditions.isNotEmpty()) {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, conditions.joinToString(" AND "))
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args.toTypedArray())
            }
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${Telephony.Sms.DATE} DESC, ${Telephony.Sms._ID} DESC")
            putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        return try {
            contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, PROJECTION, query, null)
                ?.use { cursor -> cursor.readRows(limit) }
                .orEmpty()
        } catch (_: SecurityException) {
            // READ_SMS was revoked (or never granted): the contract is an empty backfill.
            emptyList()
        }
    }

    private fun Cursor.readRows(limit: Int): List<SmsRow> {
        val id = getColumnIndexOrThrow(Telephony.Sms._ID)
        val address = getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
        val body = getColumnIndexOrThrow(Telephony.Sms.BODY)
        val date = getColumnIndexOrThrow(Telephony.Sms.DATE)
        val dateSent = getColumnIndexOrThrow(Telephony.Sms.DATE_SENT)
        val rows = ArrayList<SmsRow>(minOf(count.coerceAtLeast(0), limit))
        while (rows.size < limit && moveToNext()) {
            rows += SmsRow(
                id = getLong(id),
                address = getString(address),
                body = getString(body),
                dateMillis = getLong(date),
                dateSentMillis = if (isNull(dateSent)) 0L else getLong(dateSent),
            )
        }
        return rows
    }

    private companion object {
        val PROJECTION = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE,
            Telephony.Sms.DATE_SENT,
        )
    }
}

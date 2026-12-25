package com.manikant.valo.core.data.time

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.datetime.TimeZone

/**
 * The time zone "today", days, months, pay and statement cycles and due dates are read in: the
 * device's on the phone (QA-25), a fixed one in tests and the desktop evals. One source, so
 * nothing picks a zone of its own.
 *
 * **When the zone changes** (the user travels, or changes it in the settings): what the ledger
 * stores stays as it is. A message's time is an instant, stored as it arrived; a date-only fact (a
 * statement line, a printed date earlier than the message) is placed at a fixed hour of that date
 * when the ledger is built (midday for a statement line, the end of the day for a printed date),
 * so it keeps its printed date when the ledger is rebuilt in the new zone. Days and months are
 * worked out from the stored instants in the zone in use now, all of them in that one zone, so a
 * transaction late at night may move to the neighbouring day or month, but it is never counted in
 * two of them or in none.
 */
interface TimeZoneSource {
    /** The zone now: asked each time, never kept, so a change applies from the next read. */
    fun zone(): TimeZone

    /** Each time the zone changes; never for a fixed zone. */
    val changes: Flow<Unit> get() = emptyFlow()

    companion object {
        /** Always [zone]: tests, the evals, and the generator's personas, whose days end in India. */
        fun fixed(zone: TimeZone): TimeZoneSource = object : TimeZoneSource {
            override fun zone(): TimeZone = zone
        }

        /** A placeholder for code that holds no dates yet; the app passes the device's zone. */
        val UTC: TimeZoneSource = fixed(TimeZone.UTC)
    }
}

/** The device's zone, read each time, and the system's word each time it changes. */
internal class DeviceTimeZone(private val context: Context) : TimeZoneSource {

    override fun zone(): TimeZone = TimeZone.currentSystemDefault()

    override val changes: Flow<Unit> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_TIMEZONE_CHANGED) trySend(Unit)
            }
        }
        val filter = IntentFilter(Intent.ACTION_TIMEZONE_CHANGED)
        // A protected system broadcast: it is delivered to a receiver that isn't exported.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        awaitClose { context.unregisterReceiver(receiver) }
    }
}

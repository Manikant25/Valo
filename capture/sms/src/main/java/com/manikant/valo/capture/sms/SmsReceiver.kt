package com.manikant.valo.capture.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * New SMS, as the system delivers them. Declared in this module's manifest with
 * `BROADCAST_SMS`, so only the system can send it, and only to an app holding `RECEIVE_SMS`.
 */
class SmsReceiver :
    BroadcastReceiver(),
    KoinComponent {

    private val source: SmsSource by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent).orEmpty().filterNotNull().map {
            SmsPart(
                address = it.displayOriginatingAddress,
                body = it.displayMessageBody,
                timestampMillis = it.timestampMillis,
            )
        }
        source.onReceived(parts)
    }
}

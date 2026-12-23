package com.manikant.valo.ai.modelstore

import androidx.work.NetworkType

/** The connection the phone has now. */
enum class Connection {
    None,

    /** Wi-Fi or Ethernet: no data charges. */
    Unmetered,

    /** Mobile data, or a hotspot the system marks as metered. */
    Metered,
}

/**
 * Wi-Fi only by default (#46): the download waits for an unmetered network unless the user allowed
 * mobile data for it.
 */
object NetworkPolicy {

    /** The WorkManager constraint for the download. */
    fun networkType(allowMobileData: Boolean): NetworkType =
        if (allowMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED

    /** Whether the download may run on [connection] now. */
    fun mayDownload(allowMobileData: Boolean, connection: Connection): Boolean = when (connection) {
        Connection.None -> false
        Connection.Unmetered -> true
        Connection.Metered -> allowMobileData
    }
}

package com.manikant.valo.core.data.fx

import java.net.URL
import java.util.Locale

/**
 * The only host the daily exchange-rate download talks to, and the file it asks for: the ECB's
 * reference rates for the last 90 days, one public file that is the same for everyone. The
 * request has no query and carries nothing about the user. The network audit
 * (`checkNetworkAccess`) reads [RATE_HOST] from this file, so it stays a single literal.
 */
object RateHosts {
    const val RATE_HOST = "www.ecb.europa.eu"

    const val RATE_FILE = "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-hist-90d.xml"

    /** HTTPS on the default port to [RATE_HOST], with no user info and no query. */
    fun isAllowed(url: URL): Boolean = url.protocol == "https" &&
        (url.port == -1 || url.port == HTTPS_PORT) &&
        url.userInfo == null &&
        url.query == null &&
        url.host.lowercase(Locale.ROOT).trimEnd('.') == RATE_HOST

    private const val HTTPS_PORT = 443
}

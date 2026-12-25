package com.manikant.valo.core.data.fx

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Where the reference-rate file comes from: HTTPS in the app ([HttpsRateFile]), a fake in tests. */
fun interface RateFile {
    /** The file's text. Blocking; throws [IOException] when it can't be had. */
    fun fetch(): String
}

/**
 * [RateFile] over [HttpURLConnection] from [RateHosts.RATE_FILE]. No redirect is followed (the
 * file is served directly), so the request never leaves [RateHosts]. Like the model download, it
 * carries nothing about the user or the phone: a fixed `User-Agent`, no cookies, no cache, no
 * query. A body over [MAX_BYTES] is refused.
 */
class HttpsRateFile(
    private val url: String = RateHosts.RATE_FILE,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : RateFile {

    override fun fetch(): String {
        val target = URL(url)
        if (!RateHosts.isAllowed(target)) throw IOException("Rate host not allowed: ${target.host}")
        val connection = openConnection(target).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = TIMEOUT_MILLIS
            readTimeout = TIMEOUT_MILLIS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/xml")
        }
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) throw IOException("Rate file answered $status")
            return connection.inputStream.use(::readCapped).decodeToString()
        } finally {
            connection.disconnect()
        }
    }

    /** The whole body, or [IOException] once it passes [MAX_BYTES]. */
    private fun readCapped(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            out.write(buffer, 0, read)
            if (out.size() > MAX_BYTES) throw IOException("Rate file larger than $MAX_BYTES bytes")
        }
    }

    private companion object {
        const val BUFFER_BYTES = 8_192
        const val USER_AGENT = "Valo"
        const val TIMEOUT_MILLIS = 20_000
        const val MAX_BYTES = 1_048_576
    }
}

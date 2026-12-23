package com.manikant.valo.ai.modelstore

import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Where model bytes come from: HTTPS in the app ([HttpsModelSource]), a fake in tests. */
fun interface ModelSource {
    /**
     * Requests [url] from byte [fromByte] on (a `Range` request when it isn't 0). Blocking.
     * Throws [IOException] when the request can't be made, [BlockedHostException] when it would go
     * to a host other than [ModelHosts]'.
     */
    fun open(url: String, fromByte: Long): ModelResponse
}

/**
 * A response: [status], `Content-Length` ([contentLength], -1 if not sent), `Content-Range` and
 * the body. Close it when done.
 */
class ModelResponse(
    val status: Int,
    val contentLength: Long,
    val contentRange: String?,
    val body: InputStream,
    private val onClose: () -> Unit = {},
) : Closeable {
    override fun close() {
        try {
            body.close()
        } finally {
            onClose()
        }
    }
}

/** A request, or a redirect, that would leave [ModelHosts]' hosts or HTTPS. */
class BlockedHostException(val host: String) : IOException("Model download host not allowed: $host")

/**
 * [ModelSource] over [HttpURLConnection]. Redirects are followed by hand (at most
 * [MAX_REDIRECTS]) so that every hop is checked against [ModelHosts] before connecting. The request
 * carries nothing about the user or the phone: a fixed `User-Agent` (not the system's, which names
 * the phone model), no cookies, no cache, no query of its own.
 */
class HttpsModelSource(
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val isAllowed: (URL) -> Boolean = ModelHosts::isAllowed,
) : ModelSource {

    override fun open(url: String, fromByte: Long): ModelResponse {
        var current = URL(url)
        repeat(MAX_REDIRECTS + 1) {
            val connection = connect(current, fromByte)
            val status = connection.responseCode
            if (status in REDIRECTS) {
                current = redirectTarget(connection, current)
                return@repeat
            }
            val body = if (status < HttpURLConnection.HTTP_BAD_REQUEST) {
                connection.inputStream
            } else {
                connection.errorStream ?: ByteArrayInputStream(ByteArray(0))
            }
            return ModelResponse(
                status = status,
                contentLength = connection.contentLengthLong,
                contentRange = connection.getHeaderField("Content-Range"),
                body = body,
                onClose = connection::disconnect,
            )
        }
        throw IOException("More than $MAX_REDIRECTS redirects")
    }

    /** Checks [url] against [isAllowed], then sends the request and reads the status line. */
    private fun connect(url: URL, fromByte: Long): HttpURLConnection {
        if (!isAllowed(url)) throw BlockedHostException(url.host)
        val connection = openConnection(url).apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept-Encoding", "identity")
            if (fromByte > 0) setRequestProperty("Range", "bytes=$fromByte-")
        }
        try {
            connection.responseCode
        } catch (e: IOException) {
            connection.disconnect()
            throw e
        }
        return connection
    }

    /** Where a redirect points, resolved against [from]; the next [connect] checks it. */
    private fun redirectTarget(connection: HttpURLConnection, from: URL): URL {
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        return URL(from, location ?: throw IOException("Redirect without a Location"))
    }

    companion object {
        const val MAX_REDIRECTS = 5
        const val USER_AGENT = "Valo"
        private const val CONNECT_TIMEOUT_MS = 30_000
        private const val READ_TIMEOUT_MS = 60_000
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}

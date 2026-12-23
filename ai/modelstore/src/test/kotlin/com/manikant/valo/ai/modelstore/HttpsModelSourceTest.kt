package com.manikant.valo.ai.modelstore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class HttpsModelSourceTest {

    private val opened = mutableListOf<FakeConnection>()

    @Test
    fun followsHuggingFacesRedirectToItsCdnAndSendsTheRange() {
        val source = HttpsModelSource(openConnection = { url ->
            when (url.host) {
                "huggingface.co" -> FakeConnection(
                    url,
                    302,
                    mapOf("Location" to "https://us.aws.cdn.hf.co/xet/abc?Expires=1"),
                )

                else -> FakeConnection(url, 206, mapOf("Content-Range" to "bytes 10-19/20"), body = ByteArray(10))
            }.also { opened += it }
        })

        source.open("https://huggingface.co/r/m/resolve/${"a".repeat(40)}/f", fromByte = 10).use { response ->
            assertEquals(206, response.status)
            assertEquals("bytes 10-19/20", response.contentRange)
        }

        assertEquals(listOf("huggingface.co", "us.aws.cdn.hf.co"), opened.map { it.url.host })
        opened.forEach { connection ->
            assertEquals("bytes=10-", connection.sent["Range"])
            assertEquals(HttpsModelSource.USER_AGENT, connection.sent["User-Agent"])
            assertEquals(false, connection.instanceFollowRedirects)
        }
        assertTrue(opened.all { it.disconnected })
    }

    @Test
    fun aFreshDownloadSendsNoRange() {
        val source =
            HttpsModelSource(openConnection = { url -> FakeConnection(url, 200, emptyMap()).also { opened += it } })

        source.open("https://huggingface.co/f", fromByte = 0).close()

        assertNull(opened.single().sent["Range"])
    }

    @Test
    fun aRedirectToAnotherHostIsRefusedBeforeConnecting() {
        val source = HttpsModelSource(openConnection = { url ->
            FakeConnection(url, 302, mapOf("Location" to "https://example.com/f")).also { opened += it }
        })

        val error = assertThrows(BlockedHostException::class.java) { source.open("https://huggingface.co/f", 0) }

        assertEquals("example.com", error.host)
        assertEquals(listOf("huggingface.co"), opened.map { it.url.host })
    }

    @Test
    fun aDowngradeToHttpIsRefused() {
        val source = HttpsModelSource(openConnection = { url ->
            FakeConnection(url, 301, mapOf("Location" to "http://huggingface.co/f")).also { opened += it }
        })

        assertThrows(BlockedHostException::class.java) { source.open("https://huggingface.co/f", 0) }
    }

    @Test
    fun aRedirectLoopStops() {
        val source =
            HttpsModelSource(openConnection = { url -> FakeConnection(url, 302, mapOf("Location" to "/again")) })

        assertThrows(java.io.IOException::class.java) { source.open("https://huggingface.co/f", 0) }
    }

    private class FakeConnection(
        url: URL,
        private val status: Int,
        private val headers: Map<String, String>,
        private val body: ByteArray = ByteArray(0),
    ) : HttpURLConnection(url) {
        val sent = mutableMapOf<String, String>()
        var disconnected = false

        override fun setRequestProperty(key: String, value: String) {
            sent[key] = value
        }

        override fun getResponseCode(): Int = status

        override fun getHeaderField(name: String): String? = headers[name]

        override fun getContentLengthLong(): Long = body.size.toLong()

        override fun getInputStream(): InputStream = ByteArrayInputStream(body)

        override fun connect() = Unit

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy() = false
    }
}

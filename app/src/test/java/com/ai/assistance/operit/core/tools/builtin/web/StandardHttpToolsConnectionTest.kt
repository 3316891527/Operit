package com.ai.assistance.operit.core.tools.builtin.web

import java.net.Proxy
import java.util.concurrent.TimeUnit
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class StandardHttpToolsConnectionTest {
    @Test
    fun requestsReuseConnectionWhileKeepingCookieOptions() {
        StandardHttpTools.clearSharedCookies()
        try {
            MockWebServer().use { server ->
                server.enqueue(MockResponse().setBody("first").setHeader("Set-Cookie", "session=123; Path=/"))
                server.enqueue(MockResponse().setBody("second"))
                server.enqueue(MockResponse().setBody("third"))
                val first = StandardHttpTools.buildConfigurableClient(readTimeout = 7)
                val second = StandardHttpTools.buildConfigurableClient(readTimeout = 9, useCookies = false)
                val third = StandardHttpTools.buildConfigurableClient(readTimeout = 11)
                val request = Request.Builder().url(server.url("/connection")).build()

                first.newCall(request).execute().use { assertEquals("first", it.body?.string()) }
                second.newCall(request).execute().use { assertEquals("second", it.body?.string()) }
                third.newCall(request).execute().use { assertEquals("third", it.body?.string()) }

                val records = (1..3).map { checkNotNull(server.takeRequest(2, TimeUnit.SECONDS)) }
                assertEquals(listOf(0, 1, 2), records.map { it.sequenceNumber })
                assertNull(records[1].getHeader("Cookie"))
                assertEquals("session=123", records[2].getHeader("Cookie"))
                assertEquals(7_000, first.readTimeoutMillis)
                assertEquals(9_000, second.readTimeoutMillis)
            }
        } finally {
            StandardHttpTools.clearSharedCookies()
        }
    }

    @Test
    fun explicitTlsOverrideUsesIndependentConnectionPool() {
        val configured = StandardHttpTools.buildConfigurableClient(
            callTimeout = 2,
            followRedirects = false,
            followSslRedirects = false,
            proxyHost = "127.0.0.1",
            proxyPort = 8123,
        )
        val normal = StandardHttpTools.buildConfigurableClient()
        val tlsOverride = StandardHttpTools.buildConfigurableClient(ignoreSsl = true)

        assertSame(normal.connectionPool, configured.connectionPool)
        assertSame(normal.sslSocketFactory, configured.sslSocketFactory)
        assertNotSame(normal.connectionPool, tlsOverride.connectionPool)
        assertNotSame(normal.sslSocketFactory, tlsOverride.sslSocketFactory)
        assertEquals(2_000, configured.callTimeoutMillis)
        assertFalse(configured.followRedirects)
        assertFalse(configured.followSslRedirects)
        assertEquals(Proxy.Type.HTTP, configured.proxy?.type())
        assertNull(normal.proxy)
    }
}

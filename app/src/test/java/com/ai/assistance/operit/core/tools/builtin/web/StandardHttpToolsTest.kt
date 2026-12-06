package com.ai.assistance.operit.core.tools.builtin.web

import android.content.Context
import com.ai.assistance.operit.core.tools.HttpResponseData
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import java.util.concurrent.TimeUnit

class StandardHttpToolsTest {
    private val http = StandardHttpTools(mock<Context>())

    private fun request(vararg params: Pair<String, String>) = AITool(
        name = "http_request",
        parameters = params.map { (name, value) -> ToolParameter(name, value) }
    )

    @Test
    fun preservesExplicitContentTypeAndReturnsBinaryErrorResponses() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                MockResponse()
                    .setResponseCode(403)
                    .addHeader("Content-Type", "application/octet-stream")
                    .setBody(Buffer().write(byteArrayOf(0, -1)))
            )
            val body = "中文正文\n  "
            val result = http.httpRequest(request(
                "url" to server.url("/raw").toString(),
                "method" to "POST",
                "headers" to """{"content-type":"text/plain"}""",
                "body" to body
            ))

            assertTrue(result.error, result.success)
            val response = result.result as HttpResponseData
            assertEquals(403, response.statusCode)
            assertEquals("AP8=", response.contentBase64)
            assertEquals(2, response.size)
            val sent = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals("text/plain", sent.getHeader("Content-Type"))
            assertEquals(body, sent.body.readUtf8())
        }
    }

    @Test
    fun sendsJsonWithDefaultMediaType() = runBlocking {
        MockWebServer().use { server ->
            val json = """{"value":"中文"}"""
            server.enqueue(MockResponse().setBody(json))
            val result = http.httpRequest(request(
                "url" to server.url("/json").toString(),
                "method" to "POST",
                "body" to json
            ))

            assertTrue(result.error, result.success)
            assertEquals(json, (result.result as HttpResponseData).content)
            val sent = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals("application/json; charset=utf-8", sent.getHeader("Content-Type"))
            assertEquals(json, sent.body.readUtf8())
        }
    }

    @Test
    fun sendsAnEmptyBodyForMethodsThatRequireOne() = runBlocking {
        MockWebServer().use { server ->
            for (method in listOf("POST", "PUT", "PATCH")) {
                server.enqueue(MockResponse().setResponseCode(204))
                val result = http.httpRequest(request(
                    "url" to server.url("/empty").toString(),
                    "method" to method
                ))

                assertTrue(result.error, result.success)
                assertEquals(204, (result.result as HttpResponseData).statusCode)
                val sent = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                assertEquals(method, sent.method)
                assertEquals(0L, sent.bodySize)
            }
        }
    }
}

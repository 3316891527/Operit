package com.ai.assistance.operit.api.chat.provider.openai

import com.ai.assistance.operit.api.chat.transport.StreamingJsonRequestBody
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AstraMediaTest {
    private fun video() = JSONObject().put("type", "input_video").put("video_url", "data:video/mp4;base64,YWJj")
    private fun root(parts: JSONArray) = JSONObject().put("input", JSONArray().put(JSONObject().put("content", parts)))

    @Test
    fun matchesOnlyAstra63() {
        assertTrue(AstraMedia.matches("gpt-6.3-astra"))
        assertTrue(AstraMedia.matches("openai/gpt-6.3-astra-2026-12-01"))
        assertFalse(AstraMedia.matches("gpt-6.2-astra"))
        assertFalse(AstraMedia.matches("gpt-6.3-astra-pro"))
    }

    @Test
    fun inlineAudioNeverUploads() = runBlocking {
        val audio = JSONObject().put("type", "input_audio").put("input_audio",
            JSONObject().put("format", "mp3").put("data", "YWJj"))
        val body = root(JSONArray().put(audio))
        AstraMedia.prepare(body, Request.Builder().url("https://example.org/v1/responses").build()) { error("意外上传") }
        assertEquals("data:audio/mpeg;base64,YWJj", audio.getString("audio_url"))
        assertFalse(audio.has("input_audio"))
        assertFalse(body.has("tools"))
    }

    @Test
    fun hostedVideoUploadsOnceAndKeepsTools() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"id":"file-1"}"""))
            server.enqueue(MockResponse().setBody("{}"))
            val parts = JSONArray().put(video()).put(video())
            val body = root(parts).put("tools", JSONArray().put(JSONObject().put("type", "function")))
            val json = StreamingJsonRequestBody(body, "application/json".toMediaType())
            val request = Request.Builder().url(server.url("/gateway/v1/responses?version=1"))
                .header("X-Project", "demo").header("Content-Type", "application/json").post(json).build()
            val client = OkHttpClient()
            AstraMedia.prepare(body, request) { AstraMedia.upload(client.newCall(it)) }
            client.newCall(request).execute().close()
            assertEquals(2, server.requestCount)
            val upload = server.takeRequest()
            assertEquals("/gateway/v1/files?version=1", upload.path)
            assertEquals("demo", upload.getHeader("X-Project"))
            assertTrue(upload.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
            val form = upload.body.readUtf8()
            for (value in listOf("user_data", "video/mp4", "abc", "expires_after[seconds]", "3600")) {
                assertTrue(form.contains(value))
            }
            val sent = server.takeRequest()
            assertEquals(json.contentLength(), sent.bodySize)
            val payload = JSONObject(sent.body.readUtf8())
            assertEquals(2, payload.getJSONArray("tools").length())
            assertEquals("video_read", payload.getJSONArray("tools").getJSONObject(1).getString("type"))
            assertEquals("server", payload.getJSONArray("tools").getJSONObject(1).getString("execution"))
            for (index in 0..1) {
                val ref = payload.getJSONArray("input").getJSONObject(0).getJSONArray("content").getJSONObject(index)
                assertEquals("file-1", ref.getString("file_id"))
                assertEquals("input_video_reference", ref.getString("type"))
                assertEquals("server", ref.getString("execution"))
                assertFalse(ref.has("video_url"))
            }
        }
    }

    @Test(expected = IOException::class)
    fun uploadFailureStopsConversion() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            val request = Request.Builder().url(server.url("/v1/responses")).build()
            AstraMedia.prepare(root(JSONArray().put(video())), request) { AstraMedia.upload(OkHttpClient().newCall(it)) }
        }
    }
}

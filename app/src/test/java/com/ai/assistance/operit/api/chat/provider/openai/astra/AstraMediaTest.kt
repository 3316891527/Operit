package com.ai.assistance.operit.api.chat.provider.openai.astra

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

    @Test fun missingFilesRouteUsesLocalReadsAndStatelessReplay() = runBlocking<Unit> {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            val request = Request.Builder().url(server.url("/v1/responses")).build()
            val client = OkHttpClient()
            val parts = JSONArray().put(video()).put(video())
            val body = root(parts).put("stream", true).put("include", JSONArray().put("clock"))
            val session = checkNotNull(AstraMedia.prepare(body, request) { AstraMedia.upload(client.newCall(it)) })
            assertEquals("/v1/files", server.takeRequest().path)
            assertEquals(1, server.requestCount)
            assertFalse(body.getBoolean("stream"))
            assertFalse(body.getBoolean("store"))
            assertEquals(2, body.getJSONArray("include").length())
            assertEquals("client", body.getJSONArray("tools").getJSONObject(0).getString("execution"))
            val id = parts.getJSONObject(0).getString("video_id")
            assertEquals(id, parts.getJSONObject(1).getString("video_id"))
            assertFalse(parts.getJSONObject(0).has("file_id"))
            assertFalse(parts.getJSONObject(0).has("video_url"))
            val meta = JSONObject().put("type", "video_metadata_call").put("execution", "client")
                .put("video_id", id).put("call_id", "meta")
            val segment = JSONObject().put("type", "video_read_call").put("status", "completed")
                .put("video_id", id).put("call_id", "clip").put("compression", 0.05)
            fun response(output: JSONArray) = JSONObject().put("status", "completed").put("output", output)
                .put("usage", JSONObject().put("input_tokens", 3).put("output_tokens", 1)).toString()
            val reasoning = JSONObject().put("type", "reasoning").put("encrypted_content", "opaque")
            var rounds = 0
            val result = session.complete(response(JSONArray().put(reasoning).put(meta)), { source, call ->
                assertEquals("data:video/mp4;base64,YWJj", source)
                JSONObject().put("step", call.getString("call_id"))
            }) { next ->
                val history = next.getJSONArray("input")
                assertEquals("opaque", history.getJSONObject(1).getString("encrypted_content"))
                val last = history.getJSONObject(history.length() - 1)
                assertEquals(last.getString("call_id"), last.getJSONObject("output").getString("step"))
                if (++rounds == 1) {
                    assertEquals("video_metadata_call_output", last.getString("type"))
                    response(JSONArray().put(segment))
                } else {
                    assertEquals("client", history.getJSONObject(4).getString("execution"))
                    assertEquals(0.05, history.getJSONObject(4).getDouble("compression"), 0.0)
                    assertEquals("video_read_call_output", last.getString("type"))
                    response(JSONArray().put(JSONObject().put("type", "message")))
                }
            }
            assertEquals(2, rounds)
            assertEquals(9, JSONObject(result).getJSONObject("usage").getInt("input_tokens"))
        }
    }

    @Test(expected = IOException::class)
    fun unknownVideoIdCannotSelectALocalFile() = runBlocking<Unit> {
        val client = AstraClientVideo(root(JSONArray()), mapOf("known" to "media"))
        client.complete("""{"status":"completed","output":[{"type":"video_metadata_call","execution":"client","video_id":"unknown","call_id":"m"}]}""",
            { _, _ -> error("不应读取未知视频") }, { error("不应发送") })
    }

    @Test fun later404ConvertsAllVideosWithoutMixingExecutionModes() = runBlocking<Unit> {
        val parts = JSONArray().put(video()).put(video().put("video_url", "data:video/mp4;base64,YWJk"))
        val body = root(parts).put("tools", JSONArray().put(JSONObject().put("type", "video_read").put("execution", "server")))
        var attempts = 0
        val request = Request.Builder().url("https://example.org/v1/responses").build()
        checkNotNull(AstraMedia.prepare(body, request) {
            if (++attempts == 1) "file-1" else throw AstraMedia.FilesNotFound()
        })
        assertEquals(1, body.getJSONArray("tools").length())
        for (i in 0..1) {
            assertFalse(parts.getJSONObject(i).has("file_id"))
            assertEquals("client", parts.getJSONObject(i).getString("execution"))
        }
        assertFalse(parts.getJSONObject(0).getString("video_id") == parts.getJSONObject(1).getString("video_id"))
    }

    @Test(expected = IOException::class)
    fun uploadFailureStopsConversion() = runBlocking<Unit> {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            val request = Request.Builder().url(server.url("/v1/responses")).build()
            AstraMedia.prepare(root(JSONArray().put(video())), request) { AstraMedia.upload(OkHttpClient().newCall(it)) }
        }
    }
}

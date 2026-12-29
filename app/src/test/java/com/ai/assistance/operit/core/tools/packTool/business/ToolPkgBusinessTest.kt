package com.ai.assistance.operit.core.tools.packTool.business

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ToolPkgBusinessTest {
    @get:Rule val temp = TemporaryFolder()
    private val device = "/operitapp/data/runtime/plugin_data/device/demo"
    private fun paths() = ToolPkgBusinessPaths("demo", temp.root, File(temp.root, "shared"),
        File(temp.root, "workspace"), File(temp.root, "out"))

    @Test fun mountsAndDatabaseAreSeparate() {
        val paths = paths()
        assertNotEquals(paths.resolve("$device/cache"), paths.resolve("${device.replace("device", "space")}/cache"))
        assertNotEquals(paths.resolve("$device/db"), paths.database("$device/db"))
        assertEquals(paths.resolve("/sdcard/图片"), paths.resolve("/virtual/android/sdcard/图片"))
        assertEquals(paths.resolve("/sdcard/图片"), paths.resolve("/virtual/android/root/storage/emulated/0/图片"))
        for (bad in listOf("$device/../other", "$device//image", "${device}2/db", "$device/a\\b", "$device/a\u0000b")) {
            assertThrows(IllegalArgumentException::class.java) { paths.resolve(bad) }
        }
        for (bad in listOf("/virtual/android/documents/id", "/virtual/android/root/data", "/virtual/linux/tmp", "/virtual/windows/c")) {
            assertThrows(UnsupportedOperationException::class.java) { paths.resolve(bad) }
        }
    }

    @Test fun rejectsSymbolicLinkOutsideMount() {
        val paths = paths()
        val target = temp.newFolder("other")
        val root = paths.resolve(device).also { it.mkdirs() }
        Files.createSymbolicLink(File(root, "alias").toPath(), target.toPath())
        assertThrows(IllegalArgumentException::class.java) { paths.resolve("$device/alias/a") }
    }

    @Test fun cancellationBelongsToOneRequestAndOneHost() {
        val a = ToolPkgChatRequests()
        val b = ToolPkgChatRequests()
        val events = mutableListOf<String>()
        val release = a.capture("c") { events.add("a") }
        b.capture("c") { events.add("b") }
        assertTrue(a.cancel("c"))
        assertFalse(a.cancel("c"))
        a.capture("c") { events.add("next") }
        release()
        a.close()
        a.close()
        assertEquals(listOf("a", "next"), events)
        assertTrue(b.cancel("c"))
        assertThrows(IllegalStateException::class.java) { a.capture("c") {} }
    }

    @Test fun migrationsAndExactIntegerEdits() {
        val data = JSONObject("""{"schemaVersion":0,"values":{"old":{"x":3},"items":[{"id":"a"}]}}""")
        val schema = JSONObject("""{"version":2,"steps":[[{"op":"SplitObject","key":"old","fields":{"x":"count"}}],
            [{"op":"SplitRecords","key":"items","prefix":"row_","identity":"id"}]]}""")
        repeat(2) { ToolPkgPreferences.migrate(data, schema) }
        val values = data.getJSONObject("values")
        assertEquals("a", values.getJSONObject("row_a").getString("id"))
        ToolPkgPreferences.edit(values, JSONArray("""[{"op":"increment_integer","key":"count","delta":-2}]"""))
        assertEquals(1, values.getInt("count"))
        assertThrows(IllegalArgumentException::class.java) {
            ToolPkgPreferences.edit(values, JSONArray("""[{"op":"increment_integer","key":"count","delta":9007199254740991}]"""))
        }
    }

    @Test fun wavChecksFormatAndSamples() {
        val wave = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(40).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(4).putShort(-32768).putShort(16384).array()
        assertArrayEquals(floatArrayOf(-1f, 0.5f), toolPkgPcm16(wave), 0f)
        assertThrows(IllegalArgumentException::class.java) { toolPkgPcm16(wave.copyOf(47)) }
        wave[22] = 2
        assertThrows(UnsupportedOperationException::class.java) { toolPkgPcm16(wave) }
    }

    @Test fun modelPullPreservesChunksAndDisposesProducer() = runBlocking {
        val streams = ToolPkgModelStreams(this)
        val handle = streams.open { send -> send("第一"); send("🙂") }.getString("handle")
        assertEquals("第一", streams.next(handle).getString("value"))
        assertEquals("🙂", streams.next(handle).getString("value"))
        assertTrue(streams.next(handle).getBoolean("done"))
        assertTrue(streams.dispose(handle))
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val pending = streams.open {
            try { started.complete(Unit); awaitCancellation() } finally { stopped.complete(Unit) }
        }.getString("handle")
        withTimeout(5000) {
            started.await()
            val read = async(start = CoroutineStart.UNDISPATCHED) { runCatching { streams.next(pending) } }
            streams.close()
            stopped.await()
            assertTrue(read.await().isFailure)
        }
    }

    @Test fun textLoopback() = echo(false)
    @Test fun binaryLoopback() = echo(true)

    private fun echo(binary: Boolean) {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) { webSocket.send(text) }
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) { webSocket.send(bytes) }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, reason) }
            }))
            server.start()
            val sockets = ToolPkgBusinessSocket()
            val handle = sockets.execute(JSONObject().put("op", if (binary) "open_binary" else "open")
                .put("url", server.url("/").toString().replaceFirst("http:", "ws:")).put("connect_timeout_seconds", 5)).getString("handle")
            fun request(op: String) = JSONObject().put("op", op).put("handle", handle)
            fun event(): JSONObject {
                val end = System.nanoTime() + 5_000_000_000L
                while (System.nanoTime() < end) {
                    val events = sockets.execute(request("read")).getJSONArray("events")
                    if (events.length() > 0) return events.getJSONObject(0)
                    Thread.sleep(10)
                }
                error("Missing socket event")
            }
            sockets.use {
                assertEquals("opened", event().getString("type"))
                assertThrows(IllegalArgumentException::class.java) { ToolPkgBusinessSocket().execute(request("read")) }
                val field = if (binary) "base64" else "text"
                val body = if (binary) "AP8B" else "消息🙂"
                sockets.execute(request(if (binary) "send_binary" else "send").put(field, body))
                assertEquals(body, event().getString(field))
                sockets.execute(request("close"))
                assertThrows(IllegalArgumentException::class.java) { sockets.execute(request("read")) }
            }
            assertThrows(IllegalStateException::class.java) { sockets.execute(request("read")) }
        }
    }
}

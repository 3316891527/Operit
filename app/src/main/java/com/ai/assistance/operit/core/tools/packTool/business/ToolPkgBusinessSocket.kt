package com.ai.assistance.operit.core.tools.packTool.business

import java.io.Closeable
import java.util.UUID
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject

/** 连接和事件队列不跨容器共享；读操作一次取走已到达的事件。 */
internal class ToolPkgBusinessSocket : Closeable {
    private companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
        val client by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build() }
    }
    private class Session(val socket: WebSocket, val events: Events)
    private val sessions = mutableMapOf<String, Session>()
    private var disposed = false

    private class Events(private val binary: Boolean) : WebSocketListener() {
        private var queue = JSONArray()
        private var size = 0
        private var ended = false

        @Synchronized fun drain(): JSONArray {
            val batch = queue
            queue = JSONArray()
            size = 0
            return batch
        }

        @Synchronized private fun emit(ws: WebSocket, type: String, text: String? = null) {
            if (ended) return
            val bytes = text?.toByteArray()?.size ?: 0
            if (queue.length() >= 256 || bytes > MAX_BYTES - size) {
                queue.put(JSONObject().put("type", "error").put("message", "WebSocket receive queue capacity exceeded"))
                ended = true
                ws.cancel()
                return
            }
            size += bytes
            val item = JSONObject().put("type", type)
            if (text != null) item.put(when (type) { "error" -> "message"; "binary" -> "base64"; else -> "text" }, text)
            queue.put(item)
            ended = type == "error" || type == "closed"
        }
        override fun onOpen(webSocket: WebSocket, response: Response) = emit(webSocket, "opened")
        override fun onMessage(webSocket: WebSocket, text: String) = onMessage(webSocket, text.encodeUtf8())
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (bytes.size > MAX_BYTES) {
                emit(webSocket, "error", "WebSocket frame too large")
                webSocket.cancel()
            } else if (binary) emit(webSocket, "binary", bytes.base64())
            else {
                val text = bytes.utf8()
                if (text.encodeUtf8() == bytes) emit(webSocket, "message", text)
                else { emit(webSocket, "error", "Invalid UTF-8 frame"); webSocket.cancel() }
            }
        }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = emit(webSocket, "closed")
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = emit(webSocket, "error", "WebSocket connection failed")
    }

    @Synchronized fun execute(input: JSONObject): JSONObject {
        check(!disposed)
        val op = input.getString("op")
        if (op == "open" || op == "open_binary") {
            val url = input.getString("url")
            require(url.startsWith("ws://") || url.startsWith("wss://"))
            val timeout = input.getLong("connect_timeout_seconds")
            require(timeout in 1L..120L && sessions.size < 16)
            val id = UUID.randomUUID().toString()
            val events = Events(op == "open_binary")
            val request = Request.Builder().url(url).build()
            val socket = client.newBuilder().connectTimeout(timeout, TimeUnit.SECONDS).build().newWebSocket(request, events)
            sessions[id] = Session(socket, events)
            return JSONObject().put("op", "open").put("handle", id)
        }
        val id = input.getString("handle")
        val session = requireNotNull(sessions[id]) { "Unknown WebSocket handle" }
        when (op) {
            "read" -> return JSONObject().put("op", "read").put("events", session.events.drain())
            "send" -> {
                val text = input.getString("text")
                require(text.toByteArray().size <= MAX_BYTES)
                check(session.socket.send(text))
            }
            "send_binary" -> {
                val base64 = input.getString("base64")
                require(base64.length <= MAX_BYTES)
                check(session.socket.send(requireNotNull(base64.decodeBase64())))
            }
            "close" -> {
                sessions.remove(id)
                session.socket.close(1000, null)
                return JSONObject().put("op", "close")
            }
            else -> throw IllegalArgumentException("Invalid WebSocket operation")
        }
        return JSONObject().put("op", "send")
    }

    @Synchronized override fun close() {
        disposed = true
        sessions.values.forEach { it.socket.cancel() }
        sessions.clear()
    }
}

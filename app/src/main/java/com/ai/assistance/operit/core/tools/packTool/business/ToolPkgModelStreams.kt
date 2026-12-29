package com.ai.assistance.operit.core.tools.packTool.business

import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/** 模型流只转发提供商返回的分块。 */
internal typealias ToolPkgModelStreams = ToolPkgPullStreams<String>

/** 每个句柄限一个消费者，关闭可打断挂起中的收发。 */
internal class ToolPkgPullStreams<T : Any>(private val scope: CoroutineScope, private val timeout: Long = 180_000L) {
    private inner class Stream {
        val chunks = Channel<T>(8)
        val reading = AtomicBoolean()
        lateinit var producer: Job
    }
    private val streams = mutableMapOf<String, Stream>()
    private var closed = false

    @Synchronized fun open(onStop: () -> Unit = {}, produce: suspend (suspend (T) -> Unit) -> Unit): JSONObject {
        check(!closed && streams.size < 8) { "Too many active streams" }
        val handle = UUID.randomUUID().toString()
        val stream = Stream()
        stream.producer = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                if (timeout == Long.MAX_VALUE) produce { stream.chunks.send(it) }
                else withTimeout(timeout) { produce { stream.chunks.send(it) } }
                stream.chunks.close()
            } catch (failure: Exception) {
                stream.chunks.close(failure)
            }
        }
        streams[handle] = stream
        stream.producer.invokeOnCompletion { cause -> stream.chunks.close(cause); onStop() }
        stream.producer.start()
        return JSONObject().put("handle", handle)
    }

    suspend fun next(handle: String): JSONObject {
        val stream = synchronized(this) { requireNotNull(streams[handle]) { "Unknown stream" } }
        check(stream.reading.compareAndSet(false, true)) { "Already reading stream" }
        return try {
            val item = stream.chunks.receiveCatching()
            item.exceptionOrNull()?.let { throw it }
            JSONObject().put("done", item.isClosed).apply { if (!item.isClosed) put("value", item.getOrThrow()) }
        } finally {
            stream.reading.set(false)
        }
    }

    @Synchronized fun dispose(handle: String): Boolean {
        val stream = streams.remove(handle) ?: return false
        stream.producer.cancel()
        stream.chunks.cancel()
        return true
    }

    @Synchronized fun close() {
        closed = true
        streams.keys.toList().forEach { dispose(it) }
    }
}

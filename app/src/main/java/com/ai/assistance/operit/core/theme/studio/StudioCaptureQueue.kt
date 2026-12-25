package com.ai.assistance.operit.core.theme.studio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** 只有前台宿主持有租约。一次合成只接收本请求的帧；换宿主、取消与迟到的帧都不复用。 */
internal class StudioCaptureQueue<Input : Any, Frame : Any>(private val discard: (Frame) -> Unit) {
    class Request<I, F>(val host: Any, val input: I) {
        internal val result = CompletableDeferred<F>()
        internal var frame: F? = null
    }

    private val serial = Mutex()
    private val current = MutableStateFlow<Request<Input, Frame>?>(null)
    val pending = current.asStateFlow()
    @Volatile private var active: Any? = null
    val available get() = active != null
    val currentHost get() = active

    @Synchronized fun attach(host: Any) {
        if (active !== host) {
            active = host
            current.value?.let { fail(it, "PREVIEW_HOST_UNAVAILABLE", "Preview host changed") }
        }
    }

    @Synchronized fun detach(host: Any) {
        if (active !== host) return
        active = null
        current.value?.let { fail(it, "PREVIEW_HOST_UNAVAILABLE", "Preview host left foreground") }
    }

    @Synchronized fun complete(request: Request<Input, Frame>, frame: Frame) {
        if (current.value !== request || active !== request.host || request.result.isCompleted) {
            discard(frame)
            return
        }
        request.frame = frame
        request.result.complete(frame)
    }

    fun fail(request: Request<Input, Frame>, code: String, reason: String) = fail(request, StudioFailure(code, reason))

    @Synchronized fun fail(request: Request<Input, Frame>, failure: StudioFailure) {
        if (current.value === request) request.result.completeExceptionally(failure)
    }

    suspend fun capture(input: Input, timeoutMs: Long, stillCurrent: suspend () -> Boolean): Frame =
        withTimeoutOrNull(timeoutMs) {
            serial.withLock {
                if (!stillCurrent()) reject("PREVIEW_STALE", "Revision changed before rendering")
                val request = synchronized(this@StudioCaptureQueue) {
                    val host = active ?: reject("PREVIEW_HOST_UNAVAILABLE", "No active Compose host")
                    Request<Input, Frame>(host, input).also { current.value = it }
                }
                try {
                    val frame = request.result.await()
                    if (!stillCurrent()) reject("PREVIEW_STALE", "Revision changed while rendering")
                    currentCoroutineContext().ensureActive()
                    synchronized(this@StudioCaptureQueue) {
                        if (request.host !== active) reject("PREVIEW_HOST_UNAVAILABLE", "Preview host changed")
                        request.frame = null
                    }
                    frame
                } finally {
                    synchronized(this@StudioCaptureQueue) {
                        current.value = null
                        request.result.cancel()
                        request.frame?.let(discard)
                    }
                }
            }
        } ?: reject("PREVIEW_TIMEOUT", "Timed out waiting for a fresh frame")
}

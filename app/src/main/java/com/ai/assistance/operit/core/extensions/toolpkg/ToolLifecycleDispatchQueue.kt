package com.ai.assistance.operit.core.extensions.toolpkg

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** 宿主和插件线程都可能投递通知，消费者串行执行，生产者在容量用尽时立即返回。 */
internal class ToolLifecycleDispatchQueue<T>(
    scope: CoroutineScope,
    capacity: Int,
    private val deliver: (T) -> Unit,
    private val reportFailure: (T, Exception) -> Unit,
) {
    private val events = Channel<T>(capacity)

    init {
        scope.launch {
            for (event in events) {
                try {
                    deliver(event)
                } catch (cancelled: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    reportFailure(event, cancelled)
                } catch (error: Exception) {
                    reportFailure(event, error)
                }
            }
        }.invokeOnCompletion { events.cancel() }
    }

    fun offer(event: T): Boolean = events.trySend(event).isSuccess
}

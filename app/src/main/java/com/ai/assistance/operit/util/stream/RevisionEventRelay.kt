package com.ai.assistance.operit.util.stream

import com.ai.assistance.operit.util.markdown.SmartString
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 按顺序转发修订事件并平移跨轮次坐标；结束、失败和取消时排空剩余事件。 */
internal suspend fun Stream<String>.collectWithRevisionRelay(
    eventChannel: MutableSharedStream<TextStreamEvent>,
    roundStartLength: Int,
    onRollback: ((String) -> Unit)? = null,
    onCompletion: ((String) -> Unit)? = null,
    roundContent: SmartString? = null,
    onChunk: suspend (String) -> Unit,
) = coroutineScope {
    val providerEvents = (this@collectWithRevisionRelay as? TextStreamEventCarrier)?.eventChannel
    // 轮次缓冲只由这里写入；向下游仍发送原始增量，供外层按事件坐标回放。
    val tracker = when {
        roundContent != null -> {
            require(roundContent.isEmpty()) { "修订必须从空白轮次开始" }
            StreamingTextRevisions(roundContent)
        }
        onRollback != null || onCompletion != null -> StreamingTextRevisions()
        else -> null
    }
    val trackerMutex = Mutex()
    val collectionJob = coroutineContext.job
    val stoppingRelay = AtomicBoolean(false)
    var relayFailure: Throwable? = null
    var forwardedEventCount = 0

    suspend fun forwardEvent(event: TextStreamEvent): String? {
        // 不在事件已转发、但轮次尚未修订时挂起；排空时按同一个进度继续。
        return trackerMutex.withLock {
            eventChannel.emit(event.shiftedBy(roundStartLength))
            forwardedEventCount++
            when (event.eventType) {
                TextStreamEventType.SAVEPOINT -> {
                    tracker?.savepoint(event.id, event.contentLength)
                    null
                }
                TextStreamEventType.ROLLBACK -> {
                    val retained = tracker?.rollback(event.id, event.contentLength, event.discardedLength)
                    if (onRollback != null && relayFailure == null) retained?.toString() else null
                }
            }
        }
    }

    val relayJob =
        providerEvents?.let { events ->
            launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    events.collect { event ->
                        forwardEvent(event)?.let { onRollback?.invoke(it) }
                    }
                } catch (error: Throwable) {
                    if (error !is CancellationException ||
                        (collectionJob.isActive && !stoppingRelay.get())
                    ) {
                        relayFailure = error
                        if (error is CancellationException) {
                            collectionJob.cancel(error)
                        }
                    }
                    throw error
                }
            }
        }

    try {
        collectionJob.ensureActive()
        this@collectWithRevisionRelay.collect { content ->
            if (tracker != null) trackerMutex.withLock { tracker.append(content) }
            onChunk(content)
        }
    } finally {
        withContext(NonCancellable) {
            stoppingRelay.set(true)
            relayJob?.cancelAndJoin()
            val history = providerEvents?.replayCache.orEmpty()
            try {
                // 回调失败也要应用剩余区间，但不能重复通知已经失败的回调。
                for (index in forwardedEventCount until history.size) {
                    val snapshot = forwardEvent(history[index]) ?: continue
                    relayFailure = runCatching { onRollback?.invoke(snapshot) }.exceptionOrNull()
                }
                relayFailure?.let { throw it }
            } finally {
                if (tracker != null) onCompletion?.invoke(tracker.visibleBuffer.toString())
            }
        }
    }
}

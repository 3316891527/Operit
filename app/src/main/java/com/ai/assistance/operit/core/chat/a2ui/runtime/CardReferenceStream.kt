package com.ai.assistance.operit.core.chat.a2ui.runtime

import com.ai.assistance.operit.util.stream.MutableSharedStream
import com.ai.assistance.operit.util.stream.Stream
import com.ai.assistance.operit.util.stream.StreamingTextRevisions
import com.ai.assistance.operit.util.stream.TextStreamEvent
import com.ai.assistance.operit.util.stream.TextStreamEventCarrier
import com.ai.assistance.operit.util.stream.TextStreamEventType
import com.ai.assistance.operit.util.stream.stream
import com.ai.assistance.operit.util.stream.withEventChannel
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 工具可能在两次回复之间注册第一张卡片，因此按每次回复判断，不在回合开始时缓存。 */
internal fun Stream<String>.expandCardReferences(run: String): Stream<String> =
    if (CardDelivery.hasCards(run)) expandCardReferences { CardDelivery.resolve(run, it) } else this

/** 在卡片引用展开后重新记录修订范围，避免用模型原文坐标裁剪展开后的卡片。 */
internal fun Stream<String>.expandCardReferences(resolve: (String) -> String?): Stream<String> {
    val source = this
    if (source !is TextStreamEventCarrier) return stream {
        val decoder = CardReferenceExpander(resolve)
        source.collect { chunk ->
            val decoded = decoder.push(chunk)
            if (decoded.isNotEmpty()) emit(decoded)
        }
        val tail = decoder.finish()
        if (tail.isNotEmpty()) emit(tail)
    }
    val events = MutableSharedStream<TextStreamEvent>(replay = Int.MAX_VALUE)
    return stream<String> {
        coroutineScope {
            val tracker = StreamingTextRevisions()
            val stateMutex = Mutex()
            var decoder = CardReferenceExpander(resolve)
            var consumedEvents = 0
            var emittedLength = 0
            var retainedStart = 0
            var completed = false
            val collectionJob = coroutineContext.job
            val stopping = AtomicBoolean(false)

            suspend fun publish(content: String) {
                if (content.isEmpty()) return
                emittedLength += content.length
                emit(content)
            }

            suspend fun restore() {
                // 只在模型修订时重建解码器；正常增量始终只解码新到达的尾部。
                decoder = CardReferenceExpander(resolve)
                // 展开后的有效输出始终为最近一次重建之后的区间，长度足以确定撤回范围。
                val replacement = decoder.push(tracker.visibleBuffer.substring(0))
                if (retainedStart == emittedLength) {
                    publish(replacement)
                    return
                }
                val id = "card-revision-${UUID.randomUUID()}"
                events.emit(TextStreamEvent(TextStreamEventType.SAVEPOINT, id, retainedStart))
                events.emit(
                    TextStreamEvent(
                        TextStreamEventType.ROLLBACK,
                        id,
                        retainedStart,
                        emittedLength - retainedStart,
                    )
                )
                retainedStart = emittedLength
                publish(replacement)
            }

            suspend fun drainEvents() {
                val history = source.eventChannel.replayCache
                while (consumedEvents < history.size) {
                    val event = history[consumedEvents++]
                    when (event.eventType) {
                        TextStreamEventType.SAVEPOINT ->
                            tracker.savepoint(event.id, event.contentLength)
                        TextStreamEventType.ROLLBACK -> {
                            val before = tracker.visibleBuffer.length
                            tracker.rollback(event.id, event.contentLength, event.discardedLength)
                            // 提前到达的回滚仅登记区间，不能重发未变化的前缀。
                            if (tracker.visibleBuffer.length != before) restore()
                        }
                    }
                }
            }

            val revisions = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    source.eventChannel.collect {
                        stateMutex.withLock { drainEvents() }
                    }
                } catch (error: CancellationException) {
                    if (collectionJob.isActive && !stopping.get()) collectionJob.cancel(error)
                    throw error
                }
            }
            try {
                source.collect { chunk ->
                    stateMutex.withLock {
                        drainEvents()
                        publish(decoder.push(tracker.appendDelta(chunk)))
                    }
                }
                completed = true
            } finally {
                withContext(NonCancellable) {
                    stopping.set(true)
                    revisions.cancelAndJoin()
                    stateMutex.withLock {
                        // 文本结束或取消后，仍读取生产者最终修订；不等待事件通道关闭。
                        drainEvents()
                        if (completed) publish(decoder.finish())
                    }
                }
            }
        }
    }.withEventChannel(events)
}

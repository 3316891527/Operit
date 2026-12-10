package com.ai.assistance.operit.core.chat

import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withContext

/** 记录会话中仍持有资源的作业，直到工具或子代理真正退出。 */
internal class ChatCancellationCleanup : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ChatCancellationCleanup>

    private val pending = ConcurrentHashMap.newKeySet<Job>()

    fun track(job: Job) {
        if (pending.add(job)) job.invokeOnCompletion { pending.remove(job) }
    }

    /** 调用前已停止当前轮的生产者，确保该轮不会再登记新的作业。 */
    suspend fun awaitCompletion() {
        pending.toTypedArray().asList().joinAll()
    }
}

internal suspend fun <T> awaitToolBatch(batch: Deferred<T>): T {
    val caller = currentCoroutineContext()
    val cleanup = caller[ChatCancellationCleanup]
    cleanup?.track(batch)
    try {
        caller.ensureActive()
        return batch.await()
    } finally {
        batch.cancel()
        // 子任务等独立调用持有自己的资源租约，需要在返回前等待工具释放资源。
        if (cleanup == null) withContext(NonCancellable) { batch.join() }
    }
}

package com.ai.assistance.operit.core.chat.runtime

import com.ai.assistance.operit.util.stream.SharedStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job

internal data class ToolResponseOwner(val chatId: String, val turnId: Long)
internal data class StartedToolResponse(val owner: ToolResponseOwner, val stream: SharedStream<String>)

/** 工具发送的单次交接，短回复在调用方恢复前完成时依然可读。 */
internal class ToolResponseStart {
    private val ready = CompletableDeferred<StartedToolResponse>()
    private val finished = CompletableDeferred<Unit>()
    @Volatile var messageTimestamp: Long = 0L
    @Volatile var userTimestamp: Long? = null
    @Volatile var completedMessage: com.ai.assistance.operit.data.model.ChatMessage? = null
    fun finish() { finished.complete(Unit) }
    suspend fun awaitFinish() = finished.await()
    private val preparationJobs = mutableSetOf<Job>()

    @Volatile var isAbandoned = false
        private set
    @Volatile var owner: ToolResponseOwner? = null
        private set

    /** 登记可能跨挂起点的准备任务，例如配置解析和发送前总结。 */
    fun trackPreparation(job: Job) {
        val tracked = synchronized(this) { !isAbandoned && owner == null && preparationJobs.add(job) }
        if (!tracked) {
            if (isAbandoned && owner == null) job.cancel()
            return
        }
        job.invokeOnCompletion { failure ->
            val pending = synchronized(this) { preparationJobs.remove(job) }
            if (pending && failure != null) {
                fail(failure.message ?: "Message preparation failed")
            }
        }
    }

    /** 发送任务已登记才绑定，随后取消将按轮次执行完整的收尾。 */
    @Synchronized
    fun bind(chatId: String, turnId: Long): Boolean {
        if (isAbandoned || owner != null || ready.isCompleted) return false
        owner = ToolResponseOwner(chatId, turnId)
        preparationJobs.clear()
        return true
    }

    fun abandon(): ToolResponseOwner? {
        val boundOwner: ToolResponseOwner?
        val jobs: List<Job>
        synchronized(this) {
            isAbandoned = true
            boundOwner = owner
            jobs = preparationJobs.toList()
            preparationJobs.clear()
        }
        ready.cancel()
        jobs.forEach { it.cancel() }
        return boundOwner
    }

    fun publish(chatId: String, turnId: Long, stream: SharedStream<String>) {
        val bound = owner ?: return
        if (bound.chatId == chatId && bound.turnId == turnId && !isAbandoned) {
            ready.complete(StartedToolResponse(bound, stream))
        }
    }

    fun fail(message: String) {
        if (!ready.isCompleted) ready.completeExceptionally(IllegalStateException(message))
    }

    suspend fun await(): StartedToolResponse = ready.await()
}

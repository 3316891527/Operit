package com.ai.assistance.operit.data.repository

import com.ai.assistance.operit.data.model.ChatMessageLocatorPreview
import com.ai.assistance.operit.data.model.LocatorPreviewRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 原序号是严格早于当前时间戳的行数，同一毫秒的多条消息共享首行下标。 */
internal suspend fun indexLocatorRows(rows: List<LocatorPreviewRow>): List<ChatMessageLocatorPreview> {
    val context = currentCoroutineContext()
    val result = mutableListOf<ChatMessageLocatorPreview>()
    var previousTimestamp: Long? = null
    var groupStart = 0
    rows.forEachIndexed { index, row ->
        if (index % 256 == 0) context.ensureActive()
        if (row.timestamp != previousTimestamp) {
            groupStart = index
            previousTimestamp = row.timestamp
        }
        val preview = row.previewContent ?: return@forEachIndexed
        result.add(
            ChatMessageLocatorPreview(
                messageIndex = groupStart,
                timestamp = row.timestamp,
                sender = row.sender,
                previewContent = preview,
                contentLength = row.contentLength,
                displayMode = row.displayMode,
                isFavorite = row.isFavorite,
            )
        )
    }
    return result
}

/** 只共享执行中的查询，不缓存结果。最后一个使用方离开时取消，避免占满 Room 读线程。 */
internal class LocatorQueries(
    private val query: suspend (String, String) -> List<ChatMessageLocatorPreview>,
) {
    private class Request(val task: Deferred<List<ChatMessageLocatorPreview>>) {
        var readers = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = mutableMapOf<Pair<String, String>, Request>()
    private val scan = Mutex()

    suspend fun load(chatId: String, text: String): List<ChatMessageLocatorPreview> {
        currentCoroutineContext().ensureActive()
        val key = chatId to text.trim()
        val request = synchronized(pending) {
            val active = pending[key]?.takeUnless { it.task.isCompleted }
            val next = active ?: Request(scope.async(start = CoroutineStart.LAZY) {
                // 不同条件的长扫描也不并发抢占数据库；等待中的过期搜索可以直接取消。
                scan.withLock { query(chatId, key.second) }
            }).also { pending[key] = it }
            next.readers++
            next
        }
        try {
            return request.task.await()
        } finally {
            synchronized(pending) {
                if (--request.readers == 0) {
                    if (pending[key] === request) pending.remove(key)
                    request.task.cancel()
                }
            }
        }
    }
}

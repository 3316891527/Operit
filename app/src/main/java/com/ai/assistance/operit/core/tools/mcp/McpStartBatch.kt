package com.ai.assistance.operit.core.tools.mcp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch

/** 只复用尚未得到验证结果的批次，等待者超时或取消不会中止其他调用。 */
internal class McpStartBatch<T>(private val scope: CoroutineScope) {
    private var active: Deferred<T>? = null

    @Synchronized
    fun start(work: suspend (CompletableDeferred<T>) -> Unit): Deferred<T> {
        active?.takeUnless { it.isCompleted }?.let { return it }
        val result = CompletableDeferred<T>()
        active = result
        scope.launch {
            try {
                work(result)
            } catch (error: Exception) {
                result.completeExceptionally(error)
            }
        }.invokeOnCompletion { cause ->
            if (!result.isCompleted) {
                result.completeExceptionally(cause ?: IllegalStateException("MCP 启动未返回验证结果"))
            }
        }
        return result
    }
}

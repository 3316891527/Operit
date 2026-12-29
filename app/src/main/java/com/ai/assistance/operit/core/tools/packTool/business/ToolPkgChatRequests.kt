package com.ai.assistance.operit.core.tools.packTool.business

import java.util.concurrent.ConcurrentHashMap

/** 一个实例只属于一个引擎中的一个容器。取消精确命中发起时捕获的回复，不取消当前对话。 */
internal class ToolPkgChatRequests {
    private val requests = ConcurrentHashMap<String, () -> Unit>()

    private var closed = false
    @Synchronized fun capture(chatId: String, cancel: () -> Unit): () -> Unit {
        check(!closed) { "Plugin host closed" }
        check(requests.putIfAbsent(chatId, cancel) == null) { "Concurrent plugin reply" }
        return { requests.remove(chatId, cancel) }
    }

    fun close() {
        val ids = synchronized(this) {
            closed = true
            requests.keys.toList()
        }
        for (id in ids) cancel(id)
    }
    fun cancel(chatId: String): Boolean {
        val cancel = requests.remove(chatId) ?: return false
        cancel()
        return true
    }
}

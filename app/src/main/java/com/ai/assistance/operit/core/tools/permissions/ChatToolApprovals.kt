package com.ai.assistance.operit.core.tools.permissions

import com.ai.assistance.operit.core.tools.protocol.AITool
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 仅暴露来自聊天执行器的询问；普通插件调用和内部授权对话框不进入此表。 */
internal class ChatToolApprovals {
    private class Grant(val owner: String, val chat: String, val tool: AITool)
    private val grants = ArrayDeque<Grant>()
    private var pending: Pending? = null
    private class Pending(val id: String, val chat: String, val tool: AITool, val answer: CompletableDeferred<ToolPermissionCheckResult>)
    private val state = MutableStateFlow<List<Map<String, Any>>>(emptyList())
    val requests = state.asStateFlow()

    @Synchronized fun open(chat: String, tool: AITool, description: String, answer: CompletableDeferred<ToolPermissionCheckResult>): String {
        check(pending == null && chat.isNotBlank())
        val id = UUID.randomUUID().toString()
        pending = Pending(id, chat, tool, answer)
        val args = tool.parameters.filterNot { it.name.startsWith("__operit_") }.map { mapOf("name" to it.name, "value" to it.value) }
        state.value = listOf(mapOf("chatId" to chat, "requestId" to id, "requestedAtMillis" to System.currentTimeMillis(),
            "description" to description, "tool" to mapOf("name" to tool.name, "parameters" to args)))
        return id
    }
    @Synchronized fun close(id: String) {
        if (pending?.id != id) return
        pending = null
        state.value = emptyList()
    }
    @Synchronized fun forget(owner: String) { grants.removeAll { it.owner == owner } }
    @Synchronized fun permitted(chat: String, tool: AITool) = grants.any { it.chat == chat && it.tool == tool }
    @Synchronized fun respond(owner: String, chat: String, id: String, decision: String) {
        val item = requireNotNull(pending) { "Request expired" }
        require(item.chat == chat && item.id == id && decision in setOf("allow", "deny", "allow_session"))
        val result = if (decision == "deny") ToolPermissionCheckResult.DENIED else ToolPermissionCheckResult.GRANTED
        check(item.answer.complete(result)) { "Request already resolved" }
        if (decision == "allow_session") {
            if (grants.size == 128) grants.removeFirst()
            grants.addLast(Grant(owner, chat, item.tool))
        }
        close(id)
    }
}

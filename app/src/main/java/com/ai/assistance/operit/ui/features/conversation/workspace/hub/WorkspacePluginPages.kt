package com.ai.assistance.operit.ui.features.conversation.workspace.hub

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.packTool.parser.ToolPkgNavigationHost
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgTabRequest
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.ui.common.composedsl.LocalToolPkgHosts
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgHostEntry
import com.ai.assistance.operit.ui.common.composedsl.ToolPkgHostPage
import com.ai.assistance.operit.ui.common.composedsl.navigationSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class WorkspacePluginTab(
    val entry: ToolPkgHostEntry,
    val chatId: String,
    val request: ToolPkgTabRequest,
) {
    val identity = Triple(entry, chatId, request.id)
    val title get() = request.title ?: entry.title
}

@Composable
private fun workspaceState(chat: ChatHistory, messages: List<ChatMessage>): Map<String, Any?>? {
    val path = chat.workspace?.takeIf { it.isNotBlank() }
    val folders = listOfNotNull(path?.let { mapOf("path" to it, "name" to it.trimEnd('/').substringAfterLast('/')) })
    // 只投影聊天当前加载的窗口，不重新读取整段历史；切换聊天后不沿用旧投影。
    val projected by produceState<List<Map<String, Any?>>?>(null, chat.id, messages) {
        value = withContext(Dispatchers.Default) {
            messages.filter { it.sender == "user" || it.sender == "ai" }.map { it.navigationSnapshot() }
        }
    }
    if (projected == null) return null
    return mapOf("chatId" to chat.id, "workspacePath" to path, "workspaceFolders" to folders,
        "messages" to projected, "workspaceId" to null)
}

@Composable
internal fun WorkspaceHomeContributions(chat: ChatHistory?, messages: List<ChatMessage>) {
    val entries = LocalToolPkgHosts.current[ToolPkgNavigationHost.WORKSPACE_HOME]
    if (entries.isEmpty() || chat == null || chat.workspace.isNullOrBlank()) return
    key(chat.id, chat.workspace, chat.workspaceEnv) {
        // 不从 Compose 的 key 块提前返回，避免编译器留下 D8 无法转换的非局部返回标记。
        val state = workspaceState(chat, messages)
        if (state != null) {
            val limit = (LocalConfiguration.current.screenHeightDp * .5f).dp
            for (entry in entries) key(entry) {
                Column(Modifier.fillMaxWidth().heightIn(max = limit)) {
                    ToolPkgHostPage(entry, chat.id, state + ("input" to entry.input))
                }
            }
        }
    }
}

@Composable
internal fun WorkspacePluginPages(
    tabs: List<WorkspacePluginTab>, selected: WorkspacePluginTab?, chat: ChatHistory?,
    messages: List<ChatMessage>, visible: Boolean,
) {
    if (chat == null || tabs.isEmpty()) return
    val catalog = LocalToolPkgHosts.current
    for (tab in tabs) {
        if (tab.chatId != chat.id || tab.entry !in catalog[tab.entry.host]) continue
        key(tab.identity, chat.workspace, chat.workspaceEnv) {
            val active = visible && tab == selected
            // 文件编辑页切换到原生标签时也不能丢失尚未保存的页面状态。关闭标签才释放。
            val retain = tab.entry.host == ToolPkgNavigationHost.WORKSPACE_FILE || tab.entry.route.keepAlive
            var last by remember { mutableStateOf<Map<String, Any?>?>(null) }
            val projection = if (active) workspaceState(chat, messages) else null
            if (retain && projection != null) SideEffect { last = projection }
            val current = projection ?: last
            if (current != null) {
                ToolPkgHostPage(tab.entry, chat.id, current + ("input" to tab.request.input), visible = active)
            }
        }
    }
}

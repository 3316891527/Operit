package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.timeline

import androidx.compose.runtime.*
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgHostExtensions
import com.ai.assistance.operit.core.extensions.toolpkg.ToolPkgTextProgram
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.util.logging.AppLogger
import com.ai.assistance.operit.util.markdown.MarkdownNodeStable
import com.ai.assistance.operit.util.markdown.MarkdownProcessorType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 向插件发送上下文而非聊天正文。流式内容变化不重新调用插件。 */
@Composable
internal fun rememberDisplayPrograms(chat: String, messages: List<ChatMessage>): List<ToolPkgTextProgram> {
    val revision by ToolPkgHostExtensions.revision.collectAsState()
    if (!ToolPkgHostExtensions.hasDisplay || chat.isBlank() || messages.isEmpty()) return emptyList()
    val keys = messages.map { Triple(it.timestamp, it.sender, it.selectedVariantIndex) }
    var programs by remember(chat, keys, revision) { mutableStateOf(emptyList<ToolPkgTextProgram>()) }
    LaunchedEffect(chat, keys, revision) {
        try {
            programs = withContext(Dispatchers.IO) {
                val items = keys.mapIndexed { index, (timestamp, sender) ->
                    mapOf("timestamp" to timestamp, "sender" to sender, "depth" to keys.lastIndex - index, "isEdit" to false)
                }
                items.chunked(64).flatMap { ToolPkgHostExtensions.prepareDisplay(chat, it) }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { AppLogger.w("ToolPkgDisplay", "prepare_display: ${e.javaClass.simpleName}") }
    }
    return programs
}

/** 仅替换 Markdown 文字叶子与独立思考块，不重解码新的工具、链接和交互结构。 */
internal fun projectDisplayNodes(raw: List<MarkdownNodeStable>, program: ToolPkgTextProgram?): List<MarkdownNodeStable> {
    if (program == null) return raw
    fun project(node: MarkdownNodeStable): MarkdownNodeStable {
        if (node.type == MarkdownProcessorType.PLAIN_TEXT) return node.copy(content = program.apply("markdown", node.content))
        if (node.type == MarkdownProcessorType.XML_BLOCK) {
            val text = node.content
            val block = com.ai.assistance.operit.core.chat.protocol.ThinkingMarkup.blockAt(text)
            if (block != null && block.end == text.length) {
                val changed = program.apply("thinking", text.substring(block.bodyStart, block.bodyEnd))
                if ('<' !in changed && '>' !in changed) return node.copy(content = text.replaceRange(block.bodyStart, block.bodyEnd, changed))
            }
            return node
        }
        return if (node.children.isEmpty()) node else node.copy(children = node.children.map(::project))
    }
    return try { raw.map(::project) } catch (e: IllegalArgumentException) {
        AppLogger.w("ToolPkgDisplay", "Rejected display rule: ${e.javaClass.simpleName}")
        raw
    }
}

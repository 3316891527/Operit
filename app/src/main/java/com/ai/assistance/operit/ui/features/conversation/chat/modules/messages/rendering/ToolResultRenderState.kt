package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.rendering

import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.util.toolmarkup.ToolResultMarkup

internal data class ToolResultRenderState(
    val toolName: String,
    val status: String,
    val resultContent: String,
    val isClosed: Boolean,
) {
    val isSuccess: Boolean get() = isClosed && status.equals("success", ignoreCase = true)
}

/** 只在收到一个完整外层结果后展示终态、正文或文件差异。分片中的内层标签不决定结果状态。 */
internal fun parseToolResultForRender(content: String): ToolResultRenderState {
    val opening = content.substringBefore('>')
    val name = ChatMarkupRegex.nameAttr.find(opening)?.groupValues?.get(1).orEmpty()
    val body = ToolResultMarkup.contentFromBlockOrNull(content)
        ?: return ToolResultRenderState(name, status = "", resultContent = "", isClosed = false)
    val status = ChatMarkupRegex.statusAttr.find(opening)?.groupValues?.get(1) ?: "success"
    return ToolResultRenderState(name, status, body.trim(), isClosed = true)
}

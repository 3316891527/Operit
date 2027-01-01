package com.ai.assistance.operit.core.chat.tools

import com.ai.assistance.operit.core.chat.attachment.ChatAttachmentReferences
import com.ai.assistance.operit.core.chat.attachment.attachmentInputField
import com.ai.assistance.operit.core.tools.protocol.AITool

/** 只展开内置工具的文件输入字段，不解析命令行、目标位置、写入内容或其他环境的工作区路径。 */
internal object AttachmentToolPaths {
    fun resolve(tool: AITool, references: ChatAttachmentReferences): AITool {
        val field = attachmentInputField(tool.name) ?: return tool
        val parameter = tool.parameters.singleOrNull { it.name == field } ?: return tool
        val value = parameter.value
        val file = references.find(value)
        if (file == null) {
            require(!value.startsWith("attachment://")) { "Unknown or expired attachment. Please attach the file again." }
            return tool
        }
        val environment = if (tool.name == "copy_file") {
            tool.parameters.firstOrNull { it.name == "source_environment" }?.value
        } else null
        val source = environment ?: tool.parameters.firstOrNull { it.name == "environment" }?.value
        if (!source.isNullOrBlank() && !source.equals("android", ignoreCase = true)) return tool
        require(file.available()) { "Attachment expired or changed. Please attach the file again." }
        return tool.copy(parameters = tool.parameters.map { if (it === parameter) it.copy(value = file.file.path) else it })
    }
}

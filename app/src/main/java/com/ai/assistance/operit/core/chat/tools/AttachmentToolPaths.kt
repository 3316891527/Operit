package com.ai.assistance.operit.core.chat.tools

import com.ai.assistance.operit.core.chat.attachment.AttachmentDelivery
import com.ai.assistance.operit.core.chat.attachment.ChatAttachmentReferences
import com.ai.assistance.operit.core.chat.attachment.attachmentInputField
import com.ai.assistance.operit.core.chat.attachment.packagedFileInput
import com.ai.assistance.operit.core.tools.protocol.AITool
import org.json.JSONObject

/** 只展开内置工具的文件输入字段，不解析命令行、目标位置、写入内容或其他环境的工作区路径。 */
internal object AttachmentToolPaths {
    private fun target(tool: AITool): String? = if (tool.name == "package_proxy") {
        tool.parameters.singleOrNull { it.name == "tool_name" }?.value?.trim()
    } else tool.name

    fun accepts(tool: AITool): Boolean =
        attachmentInputField(tool.name) != null || packagedFileInput(target(tool)) != null

    fun resolve(
        tool: AITool,
        references: ChatAttachmentReferences,
        builtInFilePackage: () -> Boolean = { false },
    ): AITool {
        val packaged = packagedFileInput(target(tool))
        if (packaged != null && (references.delivery != AttachmentDelivery.FILE_PACKAGE || !builtInFilePackage())) {
            return tool
        }
        val name = packaged ?: tool.name
        val field = attachmentInputField(name) ?: return tool
        if (tool.name == "package_proxy") {
            // 只改内置文件包的单个来源字段；未知包、命令、嵌套对象和写入目标均交由原有执行链处理。
            val parameter = tool.parameters.singleOrNull { it.name == "params" } ?: return tool
            val params = runCatching { JSONObject(parameter.value) }.getOrNull() ?: return tool
            val value = params.opt(field) as? String ?: return tool
            val source = if (name == "copy_file") "source_environment" else "environment"
            val environment = if (params.has(source)) params.opt(source) else params.opt("environment")
            if (environment != null && environment !is String) return tool
            val path = resolveSource(value, environment as String?, references) ?: return tool
            return tool.copy(parameters = tool.parameters.map {
                if (it === parameter) it.copy(value = params.put(field, path).toString()) else it
            })
        }
        val parameter = tool.parameters.singleOrNull { it.name == field } ?: return tool
        val environment = if (name == "copy_file") {
            tool.parameters.firstOrNull { it.name == "source_environment" }?.value
        } else null
        val source = environment ?: tool.parameters.firstOrNull { it.name == "environment" }?.value
        val path = resolveSource(parameter.value, source, references) ?: return tool
        return tool.copy(parameters = tool.parameters.map { if (it === parameter) it.copy(value = path) else it })
    }

    private fun resolveSource(value: String, environment: String?, references: ChatAttachmentReferences): String? {
        if (!environment.isNullOrBlank() && !environment.equals("android", ignoreCase = true)) return null
        val file = references.find(value)
        if (file == null) {
            require(!value.startsWith("attachment://")) { "Unknown or expired attachment. Please attach the file again." }
            return null
        }
        require(file.available()) { "Attachment expired or changed. Please attach the file again." }
        return file.file.path
    }
}

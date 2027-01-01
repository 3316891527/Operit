package com.ai.assistance.operit.core.chat.attachment

import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.tools.prompt.ToolPrompt

internal const val FILE_TOOLS_PACKAGE = "extended_file_tools"

/** 可以读取附件不等于可以把原件交给终端，复制说明只随真实入口出现。 */
internal enum class AttachmentDelivery(val guidance: String) {
    READ("References are not shell paths."),
    COPY("For scripts, first copy the reference with copy_file to a workspace."),
    FILE_PACKAGE("For scripts, first use_package $FILE_TOOLS_PACKAGE and copy the reference with $FILE_TOOLS_PACKAGE:copy_file."),
}

/** 记录当前请求的工具声明，不根据提供方名称或用户消息推断权限。 */
internal class AttachmentToolAccess {
    private val declarations = mutableListOf<List<ToolPrompt>>()

    /** 文本工具分别生成中英文模板。保留两份候选，在提示词最终定稿后核实实际出现的声明。 */
    fun recordTextTools(tools: List<ToolPrompt>) {
        declarations.add(tools)
    }

    fun delivery(
        directToolsAllowed: Boolean,
        nativeTools: List<ToolPrompt>?,
        history: List<PromptTurn>,
        filePackageAvailable: () -> Boolean,
    ): AttachmentDelivery? {
        if (!directToolsAllowed) return null
        val tools = nativeTools ?: declarations.firstNotNullOfOrNull { candidate ->
            val read = candidate.singleOrNull { it.name == "read_file" } ?: return@firstNotNullOfOrNull null
            val system = history.firstOrNull {
                it.kind == PromptTurnKind.SYSTEM && read.toString() in it.content
            } ?: return@firstNotNullOfOrNull null
            candidate.filter { it.toString() in system.content }
        } ?: return null
        fun accepts(name: String, field: String, type: String = "string"): Boolean =
            tools.singleOrNull { it.name == name }?.parametersStructured
                ?.singleOrNull { it.name == field }?.type == type

        if (!accepts("read_file", "path")) return null
        if (accepts("copy_file", "source") && accepts("copy_file", "destination")) return AttachmentDelivery.COPY
        val canInvokePackage = nativeTools == null ||
            (accepts("package_proxy", "tool_name") && accepts("package_proxy", "params", "object"))
        if (canInvokePackage && accepts("use_package", "package_name") && filePackageAvailable()) {
            return AttachmentDelivery.FILE_PACKAGE
        }
        return AttachmentDelivery.READ
    }
}

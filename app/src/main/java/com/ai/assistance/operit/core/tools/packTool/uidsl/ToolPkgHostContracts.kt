package com.ai.assistance.operit.core.tools.packTool.uidsl

import kotlinx.serialization.json.*

/** 仅转换已通过登记校验的 JSON，保留空值、数组、布尔值及数值类型。 */
internal fun JsonElement.navigationValue(): Any? = when (this) {
    JsonNull -> null
    is JsonObject -> mapValues { it.value.navigationValue() }
    is JsonArray -> map { it.navigationValue() }
    is JsonPrimitive -> if (isString) content else booleanOrNull ?: longOrNull ?: double
}

internal data class ToolPkgTabRequest(val id: String?, val title: String?, val input: Map<String, Any?>) {
    companion object {
        fun parse(args: Map<String, Any?>): ToolPkgTabRequest? {
            val input = args.toMutableMap()
            val id = input.remove("workspaceTabId")
            val title = input.remove("workspaceTabTitle")
            if (id != null && (id !is String || id.isBlank())) return null
            if (title != null && (title !is String || title.isBlank())) return null
            return ToolPkgTabRequest(id as? String, title as? String, input)
        }
    }
}

/** 文件筛选从不授予读权限。声明了限制时，未知大小和无效限制均不能通过。 */
internal fun acceptsWorkspaceFile(params: Any?, name: String, size: Long?): Boolean {
    if (params !is Map<*, *>) return false
    val extensions = params["extensions"] as? List<*> ?: return false
    val limit = params["maxBytes"]
    if (limit != null && (limit !is Long || limit < 0 || size == null || size !in 0L..limit)) return false
    return extensions.any { it is String && it.isNotBlank() && name.endsWith(".$it", ignoreCase = true) }
}

/** 展示回执只对创建请求的宿主生效；关闭或完成后，不允许迟到的动作重新提交。 */
internal class ToolPkgPresentation(val requestId: String) {
    private var active = true
    fun close() { active = false }

    fun receive(result: Map<String, Any?>, complete: (Any?) -> Unit, cancel: () -> Unit) {
        if (!active || result["requestId"] != requestId) return
        when (result["type"]) {
            "toolpkg.presentation.complete" -> {
                if (!result.containsKey("value")) return
                close()
                complete(result["value"])
            }
            "toolpkg.presentation.cancel" -> {
                close()
                cancel()
            }
        }
    }
}

internal data class ToolPkgTextAttachment(val name: String, val content: String) {
    companion object {
        // 不把插件提供的路径、URI 或未向本机宿主提交的文件元数据当成本地附件。
        fun parse(value: Any?): ToolPkgTextAttachment? {
            if (value !is Map<*, *> || value.size != 4 || value["type"] != "text" || value["mediaType"] != "text/plain") return null
            val name = value["name"] as? String ?: return null
            if (name.isBlank() || name == "." || name == ".." || name.any { it == '/' || it == '\\' || it.isISOControl() }) return null
            return ToolPkgTextAttachment(name, value["content"] as? String ?: return null)
        }
    }
}

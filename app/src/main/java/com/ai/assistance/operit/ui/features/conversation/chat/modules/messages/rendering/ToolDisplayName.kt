package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.rendering

import com.ai.assistance.operit.core.chat.protocol.XmlEscaper

/** 只用代理请求中已经闭合的 tool_name 更新展示名，不能把结果或参数示例当作调用目标。 */
internal fun resolveToolDisplayNameForRender(toolName: String, rawTarget: String?): String {
    if (toolName != "package_proxy" && toolName != "proxy") return toolName
    val target = XmlEscaper.unescape(rawTarget.orEmpty().trim(), stripCdata = true).trim()
    return target.ifBlank { toolName }
}

private val proxyTargetPattern = Regex("""<param\s+name="tool_name">([\s\S]*?)</param>""")

internal fun toolDisplayName(toolName: String, params: String): String {
    if (toolName != "package_proxy" && toolName != "proxy") return toolName
    return resolveToolDisplayNameForRender(toolName, proxyTargetPattern.find(params)?.groupValues?.get(1))
}

package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.rendering

import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.XmlEscaper
import okio.utf8Size

/** 只认当前请求自己的结束标签。参数中的自闭合标签不能让计数提前消失。 */
internal fun isToolRequestClosed(xml: String): Boolean {
    val tag = ChatMarkupRegex.extractOpeningTagName(xml) ?: return false
    val end = xml.trimEnd()
    return end.endsWith("</$tag>") || (end.endsWith("/>") && end.indexOf('>') == end.lastIndex)
}

/** 每张生成中的卡片独立计数。只对新到的参数正文解码，不为长命令反复分配整段 UTF-8 数组。 */
internal class ToolArgumentCounter(toolName: String) {
    private val proxy = toolName == "package_proxy" || toolName == "proxy"
    private var previous = ""
    private var cursor = 0
    private var bytes = 0L
    private var inValue = false
    private var cdata = false

    fun measure(xml: String): Long {
        // 回滚、同长度改写和条目复用都以当前快照为准，不将旧卡片的进度累加进来。
        if (!xml.startsWith(previous)) {
            cursor = 0
            bytes = 0L
            inValue = false
            cdata = false
        }
        previous = xml
        while (cursor < xml.length) {
            if (!inValue) {
                val start = xml.indexOf("<param", cursor)
                if (start < 0) break
                val afterName = start + "<param".length
                if (afterName == xml.length) break
                if (!xml[afterName].isWhitespace() && xml[afterName] != '>') {
                    cursor = afterName
                    continue
                }
                val end = xml.indexOf('>', afterName)
                if (end < 0) break
                val opening = xml.substring(start, end + 1)
                cursor = end + 1
                // 代理的 tool_name 只用于路由。params 的 JSON 正文按接收顺序计数，不在闭合时改算另一份序列化结果。
                inValue = !opening.endsWith("/>") &&
                    (!proxy || ChatMarkupRegex.extractOpeningTagAttribute(opening, "name") == "params")
                continue
            }
            if (xml.startsWith("<![CDATA[", cursor) && !cdata) {
                cursor += "<![CDATA[".length
                cdata = true
                continue
            }
            if (xml.startsWith("]]>", cursor) && cdata) {
                cursor += "]]>".length
                cdata = false
                continue
            }
            if (!cdata && xml.startsWith("</param>", cursor)) {
                cursor += "</param>".length
                inValue = false
                continue
            }
            // 分块可以截在标签、实体或代理对中间。未确定的尾部留给下一帧。
            val start = cursor
            var hasEntity = false
            while (cursor < xml.length) {
                val ch = xml[cursor]
                if (ch == '<' && !cdata && (xml.matchesMarker(cursor, "</param>") || xml.matchesMarker(cursor, "<![CDATA["))) break
                if (ch == ']' && cdata && xml.matchesMarker(cursor, "]]>")) break
                if (ch == '&' && !cdata) {
                    if (XmlEscaper.hasIncompleteEntity(xml, cursor)) break
                    hasEntity = true
                }
                if (ch.isHighSurrogate() && cursor == xml.lastIndex) break
                cursor++
            }
            if (cursor == start) break
            bytes += if (hasEntity) {
                XmlEscaper.unescape(xml.substring(start, cursor)).utf8Size()
            } else {
                xml.utf8Size(start, cursor)
            }
        }
        return bytes
    }

    private fun String.matchesMarker(start: Int, marker: String): Boolean =
        regionMatches(start, marker, 0, minOf(marker.length, length - start))
}

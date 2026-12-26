package com.ai.assistance.operit.core.chat.a2ui.protocol

import com.ai.assistance.operit.core.icons.LucideIconData
import kotlinx.serialization.json.*

/** 识别历史短名时不实例化 Compose 矢量；契约测试保证短名与渲染映射完全相同。 */
internal object CardIconIndex {
    val aliases = setOf(
        "check", "info", "settings", "person", "home", "star",
        "warning", "search", "calendar", "folder", "edit", "calendarToday",
        "play", "flag", "time", "list", "fire", "food",
        "code", "upload", "download", "lock", "chat", "build",
        "phone", "smartphone", "globe", "language", "browser", "computer",
        "terminal", "server", "storage", "cloud", "extension", "shield",
        "mic", "audio", "image", "video", "document", "link",
        "chart", "science", "lightbulb", "robot", "wifi", "delete",
        "accountCircle", "add", "arrowBack", "arrowForward", "attachFile", "call",
        "camera", "close", "error", "event", "fastForward", "favorite",
        "favoriteOff", "help", "locationOn", "lockOpen", "mail", "menu",
        "moreHoriz", "moreVert", "notifications", "notificationsOff", "pause", "payment",
        "photo", "print", "refresh", "rewind", "send", "share",
        "shoppingCart", "skipNext", "skipPrevious", "starHalf", "starOff", "stop",
        "visibility", "visibilityOff", "volumeDown", "volumeMute", "volumeOff", "volumeUp",
    )
    fun contains(name: String?): Boolean = name != null &&
        (name in aliases || name.removePrefix("lucide:") in LucideIconData.entries)

    fun search(query: String, limit: Int, offset: Int): String {
        val needle = query.trim().lowercase().take(80).removePrefix("lucide:")
        val terms = needle.split(Regex("[\\s_-]+")).filter(String::isNotEmpty)
        val matches = LucideIconData.entries.filter { (name, data) ->
            val keywords = name.replace('-', ' ') + " " + data.substringAfterLast('\t')
            terms.all { it in keywords }
        }.keys.sortedWith(compareBy<String> { if (it == needle) 0 else 1 }.thenBy { it })
        val start = offset.coerceIn(0, matches.size)
        val items = matches.drop(start).take(limit.coerceIn(1, 100))
        return buildJsonObject {
            put("library", "Lucide")
            put("version", LucideIconData.VERSION)
            put("total", matches.size)
            put("icons", JsonArray(items.map { JsonPrimitive("lucide:$it") }))
            put("next_offset", if (start + items.size < matches.size) JsonPrimitive(start + items.size) else JsonNull)
        }.toString()
    }
}

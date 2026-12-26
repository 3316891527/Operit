package com.ai.assistance.operit.core.theme.studio

import java.io.File
import java.util.UUID
import kotlinx.serialization.json.*

/** 只在用户消息实际携带文件时登记。引用不是路径，输入 JSON 无法为自己创建访问权。 */
internal object StudioOriginals {
    private data class Grant(
        val chat: String, val actor: String?, val path: String, val name: String, val bytes: Long,
        val expires: Long, var image: String? = null,
    )
    private val grants = linkedMapOf<String, Grant>()
    private const val TTL = 60L * 60 * 1000
    private fun trim(now: Long) { grants.entries.removeAll { it.value.expires <= now } }

    @Synchronized fun register(chat: String?, actor: String?, path: String, name: String, bytes: Long,
        now: Long = System.currentTimeMillis()): String? {
        if (chat.isNullOrBlank() || !File(path).isAbsolute || bytes < 0) return null
        trim(now)
        val id = UUID.randomUUID().toString()
        grants[id] = Grant(chat, actor, path, name.take(160), bytes, now + TTL)
        if (grants.size > 128) grants.remove(grants.keys.first())
        return id
    }
    @Synchronized fun bindImage(attachment: String?, image: String) {
        if (attachment != null && image.isNotBlank() && image != "error") grants[attachment]?.image = image
    }
    @Synchronized fun describe(chat: String?, actor: String?, now: Long = System.currentTimeMillis()): JsonArray {
        trim(now)
        return buildJsonArray {
            grants.entries.filter { it.value.chat == chat && it.value.actor == actor }.takeLast(12).forEach { (id, row) ->
                addJsonObject {
                    put("id", id); put("name", row.name); put("bytes", row.bytes); put("expires_at", row.expires)
                    row.image?.let { put("image_id", it) }
                }
            }
        }
    }
    @Synchronized fun lookup(chat: String?, actor: String?, id: String, image: Boolean,
        now: Long = System.currentTimeMillis()): Pair<String, Long> {
        trim(now)
        val match = grants.entries.singleOrNull { (key, row) ->
            row.chat == chat && row.actor == actor && (if (image) row.image == id else key == id)
        }?.value ?: reject(if (image) "ORIGINAL_UNAVAILABLE" else "SOURCE_UNAVAILABLE", "No matching original in this conversation")
        return match.path to match.bytes
    }
}

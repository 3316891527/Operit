package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.ThemeScriptAppearance
import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.forMode
import kotlinx.serialization.json.*

/** 只比较外观自身。保留“未出现”与显式 null 的区别，按片段索引而非按点号拆分。 */
internal object StudioResolution {
    private const val MAX_BYTES = 16 * 1024

    private fun locate(value: JsonElement, path: JsonArray): JsonElement? {
        var node = value
        for (part in path) {
            val key = part.jsonPrimitive
            node = when (val owner = node) {
                is JsonObject -> if (key.isString) owner[key.content] else reject("INVALID_ARGUMENT", "Expected an object key")
                is JsonArray -> if (key.isString) reject("INVALID_ARGUMENT", "Expected an array index") else owner.getOrNull(key.int)
                else -> null
            } ?: return null
        }
        return node
    }

    fun describe(base: ThemeScriptAppearance, final: ThemeScriptAppearance, args: JsonObject, env: StudioRenderEnvironment, scope: String): JsonObject {
        val mode = requireNotNull(args.text("mode"))
        val path = args["path"]?.jsonArray ?: JsonArray(emptyList())
        if (path.size > ThemeScriptContract.MAX_JSON_DEPTH) reject("INVALID_ARGUMENT", "Path too deep")
        val values = listOf(base, base.forMode(mode), final).map { locate(ThemeScriptContract.json.encodeToJsonElement(it), path) }
        if (values.all { it == null }) reject("UNKNOWN_FIELD", "Path missing in all three appearances")
        val names = listOf("base", "mode_input", "resolved")
        val stamp = fingerprint(scope, env.id, mode, path.toString(), values.joinToString { it?.toString() ?: "absent" })
        val cursor = args.text("cursor")
        val offset = if (cursor == null) 0 else {
            val i = cursor.substringBefore(':').toIntOrNull()
            if (i == null || i <= 0 || cursor != "$i:$stamp") reject("CURSOR_STALE", "Resolution query or input changed")
            i
        }
        return buildJsonObject {
            put("mode", mode); put("path", path); put("changed_by_script", values[1] != values[2])
            put("environment_id", env.id); put("target_revision", env.targetRevision)
            put("diagnostics", JsonArray(emptyList()))
            put("absent", names.filterIndexed { i, _ -> values[i] == null }.strings())
            val keys = values.filterIsInstance<JsonObject>().flatMap { it.keys }.distinct().sorted()
            val paged = values.sumOf { it?.toString()?.toByteArray()?.size ?: 0 } > MAX_BYTES
            if (!paged) {
                if (offset != 0) reject("CURSOR_STALE", "Resolution no longer paginated")
                names.forEachIndexed { index, name -> put(name, values[index] ?: JsonNull) }
                put("complete", true)
            } else {
                if (keys.isEmpty() || values.any { it != null && it !is JsonObject }) {
                    reject("RESOURCE_LIMIT", "Select a narrower path")
                }
                if (offset !in keys.indices) reject("CURSOR_STALE", "Invalid page offset")
                var end = offset
                var size = 0
                while (end < keys.size) {
                    val key = keys[end]
                    val bytes = values.sumOf { (it as? JsonObject)?.get(key)?.let { v ->
                        JsonObject(mapOf(key to v)).toString().toByteArray().size
                    } ?: 0 }
                    if (size + bytes > MAX_BYTES) break
                    size += bytes; end++
                }
                if (end == offset) reject("RESOURCE_LIMIT", "Select the indicated subtree") { put("key", keys[offset]) }
                val pageKeys = keys.subList(offset, end).toSet()
                names.forEachIndexed { i, name ->
                    val value = values[i] as? JsonObject
                    put(name, if (value == null) JsonNull else JsonObject(value.filterKeys { it in pageKeys }))
                }
                put("complete", end == keys.size); put("partial", true)
                if (end < keys.size) put("next_cursor", "$end:$stamp")
            }
        }
    }
}

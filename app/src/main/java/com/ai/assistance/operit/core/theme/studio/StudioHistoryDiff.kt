package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonDocument
import com.ai.assistance.operit.data.theme.studio.StudioHistorySide
import kotlinx.serialization.json.*

/** 历史比较不解码二进制素材。大字段返回位置与长度，避免工具正文被截成半个 JSON。 */
internal object StudioHistoryDiff {
    private val StudioHistorySide.entry get() = manifest.entry
    private fun StudioHistorySide.text(name: String): String {
        val canonical = StudioSources.canonical(manifest, source, name)
        val buffer = buffers[name]
        return if (buffer != null && (buffer.pending || buffer.canonical == canonical)) buffer.text else canonical
    }

    private fun JsonObjectBuilder.putValue(key: String, value: JsonElement?) {
        if (value == null) return
        val bytes = value.toString().toByteArray().size
        if (bytes <= 640) put(key, value) else {
            put("${key}_bytes", bytes); put("${key}_omitted", true)
        }
    }

    private fun select(root: JsonElement, path: JsonArray): JsonElement? {
        var node = root
        for (part in path) {
            val key = part.jsonPrimitive
            node = when (node) {
                is JsonObject -> if (key.isString) node[key.content] else null
                is JsonArray -> if (key.isString) null else node.getOrNull(key.int)
                else -> null
            } ?: return null
        }
        return node
    }

    private fun compareJson(a: JsonElement?, b: JsonElement?, path: List<JsonElement>, file: String, out: MutableList<JsonObject>) {
        if (a == b) return
        when {
            a is JsonObject && b is JsonObject -> (a.keys + b.keys).sorted().forEach { key ->
                compareJson(a[key], b[key], path + JsonPrimitive(key), file, out)
            }
            a is JsonArray && b is JsonArray -> repeat(maxOf(a.size, b.size)) { index ->
                compareJson(a.getOrNull(index), b.getOrNull(index), path + JsonPrimitive(index), file, out)
            }
            else -> out.add(buildJsonObject {
                put("kind", "json_changes"); put("file", file); put("path", JsonArray(path))
                put("op", when { a == null -> "add"; b == null -> "remove"; else -> "replace" })
                putValue("before", a); putValue("after", b)
            })
        }
    }

    private fun hunk(before: String, after: String, file: String): JsonObject {
        fun lines(raw: String): List<String> {
            val starts = StudioPatch.lines(raw)
            return starts.mapIndexed { i, start -> raw.substring(start, starts.getOrNull(i + 1) ?: raw.length) }
        }
        val a = lines(before); val b = lines(after)
        var prefix = 0; var suffix = 0
        val common = minOf(a.size, b.size)
        while (prefix < common && a[prefix] == b[prefix]) prefix++
        while (prefix + suffix < common && a[a.lastIndex - suffix] == b[b.lastIndex - suffix]) suffix++
        return buildJsonObject {
            put("kind", "text_hunks"); put("file", file); put("start_line", prefix + 1)
            put("removed_lines", a.size - prefix - suffix); put("added_lines", b.size - prefix - suffix)
            putValue("before", a.subList(prefix, a.size - suffix).strings())
            putValue("after", b.subList(prefix, b.size - suffix).strings())
        }
    }

    fun compare(before: StudioHistorySide, after: StudioHistorySide, args: JsonObject, scope: String): JsonObject {
        val path = args["path"]?.jsonArray
        val file = args.text("file") ?: if (path != null) "theme.json" else null
        val rows = mutableListOf<JsonObject>()
        val files = linkedSetOf<String>()
        if (file != null && file !in setOf("manifest.json", "theme.json", before.entry, after.entry)) {
            reject("INVALID_ARGUMENT", "File is not an entry in either version")
        }
        if (path != null && file?.endsWith(".js") == true) reject("INVALID_ARGUMENT", "Path requires JSON")
        for (name in listOf("theme.json", "manifest.json")) {
            if (file != null && name != file) continue
            val left = before.text(name); val right = after.text(name)
            val a = ThemeJsonDocument.parse(left); val b = ThemeJsonDocument.parse(right)
            val start = rows.size
            if (a.failure != null || b.failure != null) {
                if (path != null) reject("SOURCE_PENDING", "Cannot select a subtree in invalid JSON")
                if (left != right) rows.add(hunk(left, right, name))
            } else if (path != null) {
                val x = select(a.requireRoot(), path); val y = select(b.requireRoot(), path)
                if (x == null && y == null) reject("PATCH_NOT_FOUND", "Path absent in both versions")
                compareJson(x, y, path, name, rows)
            } else if (left != right) {
                val x = a.requireRoot(); val y = b.requireRoot()
                // 默认只在外观视图报告一次；显式选择清单时保留完整树。
                if (file == null && name == "manifest.json" && x is JsonObject && y is JsonObject) {
                    compareJson(JsonObject(x - "appearance"), JsonObject(y - "appearance"), emptyList(), name, rows)
                } else compareJson(x, y, emptyList(), name, rows)
                if (x == y) rows.add(hunk(left, right, name))
            }
            if (rows.size > start) files.add(name)
        }
        if (file == null || file.endsWith(".js")) {
            val a = before.text(before.entry); val b = after.text(after.entry)
            if (a != b) rows.add(hunk(a, b, after.entry))
            if (a != b || before.entry != after.entry) { files.add(before.entry); files.add(after.entry) }
        }
        if (file == null) (before.assets.keys + after.assets.keys).sorted().forEach { id ->
            val a = before.assets[id]; val b = after.assets[id]
            if (a != b) rows.add(buildJsonObject {
                put("kind", "asset_changes"); put("asset_id", id)
                a?.let { put("before_path", it.path); put("before_bytes", it.size) }
                b?.let { put("after_path", it.path); put("after_bytes", it.size) }
                put("content_changed", a?.blob != b?.blob)
            })
        }
        val result = page(rows, args, "$scope:${before.revision}:${after.revision}")
        val items = result.getValue("items").jsonArray.map { it.jsonObject }
        return buildJsonObject {
            put("from_revision", before.revision); put("to_revision", after.revision); put("files", files.strings())
            for (kind in listOf("json_changes", "text_hunks", "asset_changes")) {
                put(kind, JsonArray(items.filter { it.text("kind") == kind }.map { JsonObject(it - "kind") }))
            }
            put("complete", result.getValue("complete")); result["next_cursor"]?.let { put("next_cursor", it) }
        }
    }
}

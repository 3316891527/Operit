@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.authoring.ThemeJsonDocument
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceSchema
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.*

/** 只在不可变快照上工作。定位失败时抛出带编辑序号的错误，不产生任何磁盘副作用。 */
internal object StudioPatch {
    private val newline = Regex("\\r\\n|[\\r\\n]")
    private val textOps = setOf("replace_text", "replace_lines")

    fun lines(text: String): List<Int> = buildList {
        add(0)
        newline.findAll(text).forEach { add(it.range.last + 1) }
    }

    fun range(text: String, start: Int?, end: Int?): IntRange {
        val offsets = lines(text)
        val first = start ?: 1
        val last = end ?: offsets.size
        if (first !in 1..offsets.size || last !in first..offsets.size) reject("INVALID_ARGUMENT", "Invalid line interval")
        var stop = offsets.getOrNull(last) ?: text.length
        if (last < offsets.size) {
            --stop
            if (text[stop] == '\n' && stop > 0 && text[stop - 1] == '\r') --stop
        }
        return offsets[first - 1] until stop
    }

    private fun replace(text: String, edit: JsonObject): String {
        val old = requireNotNull(edit.text("old"))
        val replacement = requireNotNull(edit.text("new"))
        val region = if (edit.text("op") == "replace_lines") {
            val rows = range(text, edit.number("start_line"), edit.number("end_line"))
            if (text.substring(rows) != old) reject("PATCH_TEST_FAILED", "Original lines differ")
            rows
        } else {
            if (old.isEmpty()) reject("INVALID_ARGUMENT", "Empty search text")
            val index = text.indexOf(old)
            if (index < 0) reject("PATCH_NOT_FOUND", "Text not found")
            if (text.indexOf(old, index + 1) >= 0) reject("PATCH_AMBIGUOUS", "Text not unique")
            index until index + old.length
        }
        return text.replaceRange(region, replacement)
    }

    private fun index(part: JsonPrimitive, size: Int): Int {
        if (part.isString) reject("INVALID_ARGUMENT", "Array index must be an integer")
        return part.intOrNull?.takeIf { it in 0 until size } ?: reject("PATCH_NOT_FOUND", "Invalid array index")
    }

    fun value(root: JsonElement, path: JsonArray): JsonElement = path.fold(root) { current, segment ->
        val part = segment.jsonPrimitive
        when (current) {
            is JsonObject -> {
                if (!part.isString) reject("INVALID_ARGUMENT", "Object key must be a string")
                current[part.content] ?: reject("PATCH_NOT_FOUND", "Missing object field")
            }
            is JsonArray -> current[index(part, current.size)]
            else -> reject("PATCH_NOT_FOUND", "Expected a container")
        }
    }

    private fun editJson(file: String, root: JsonElement, edit: JsonObject): JsonElement {
        val path = edit.getValue("path").jsonArray.map { it.jsonPrimitive }
        if (path.size > com.ai.assistance.operit.data.theme.script.ThemeScriptContract.MAX_JSON_DEPTH) reject("INVALID_ARGUMENT", "Path too deep")
        val op = edit.text("op")
        fun update(node: JsonElement?, level: Int): JsonElement? {
            if (level == path.size) return when (op) {
                "test" -> {
                    if (node != edit["value"]) reject("PATCH_TEST_FAILED", "Value or type differs")
                    node
                }
                "set" -> edit.getValue("value")
                "remove" -> {
                    if (level == 0) reject("INVALID_ARGUMENT", "Cannot remove root")
                    if (node == null) reject("PATCH_NOT_FOUND", "Missing value")
                    null
                }
                "insert" -> {
                    val items = (node as? JsonArray)?.toMutableList() ?: reject("PATCH_NOT_FOUND", "Expected array")
                    val pos = requireNotNull(edit.number("index"))
                    if (pos !in 0..items.size) reject("PATCH_NOT_FOUND", "Invalid insertion index")
                    items.add(pos, edit.getValue("value")); JsonArray(items)
                }
                else -> reject("INVALID_ARGUMENT", "Unknown structural operation")
            }
            val part = path[level]
            if (node is JsonArray) {
                val i = index(part, node.size)
                val updated = update(node[i], level + 1)
                val list = node.toMutableList()
                if (updated == null) list.removeAt(i) else list[i] = updated
                return JsonArray(list)
            }
            if (!part.isString) reject("INVALID_ARGUMENT", "Object key must be a string")
            val parent = path.take(level).map { it.content }
            if (node == null && op == "set") {
                val descriptor = ThemeSourceSchema.descriptorAt(ThemeSourceSchema.root(file), parent)
                if (descriptor?.kind !in setOf(StructureKind.CLASS, StructureKind.MAP)) {
                    reject("PATCH_NOT_FOUND", "Cannot create this parent")
                }
            } else if (node !is JsonObject) reject("PATCH_NOT_FOUND", "Parent is not an object")
            val name = part.content
            if (op == "set" && ThemeSourceSchema.allowedKeys(parent)?.contains(name) == false) {
                reject("UNKNOWN_FIELD", "Unknown target ID")
            }
            val fields = (node as? JsonObject).orEmpty().toMutableMap()
            val updated = update(fields[name], level + 1)
            if (updated == null) fields.remove(name) else fields[name] = updated
            return JsonObject(fields)
        }
        return checkNotNull(update(root, 0))
    }

    fun apply(file: String, source: String, edits: JsonArray): String {
        val text = edits.first().jsonObject.text("op") in textOps
        if (!text && file.endsWith(".js")) reject("INVALID_ARGUMENT", "JavaScript requires text edits")
        var result = source
        edits.forEachIndexed { i, item ->
            val edit = item.jsonObject
            try {
                if ((edit.text("op") in textOps) != text) reject("INVALID_ARGUMENT", "Mixed patch types")
                result = if (text) replace(result, edit) else {
                    val doc = ThemeJsonDocument.parse(result)
                    if (doc.failure != null) reject("SOURCE_INVALID", "Repair the JSON text before structured edits")
                    val root = doc.requireRoot()
                    val next = editJson(file, root, edit)
                    if (root == next) result else next.toString()
                }
                StudioSources.budget(file).check(result.toByteArray().size.toLong())
            } catch (problem: StudioFailure) {
                throw problem.at("edit_index", i)
            } catch (limit: com.ai.assistance.operit.data.theme.script.ThemeResourceLimitException) {
                throw StudioSources.limitFailure(limit).at("edit_index", i)
            }
        }
        return result
    }
}

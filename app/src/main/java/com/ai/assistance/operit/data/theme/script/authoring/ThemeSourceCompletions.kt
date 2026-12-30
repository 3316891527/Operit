@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.ai.assistance.operit.data.theme.script.authoring

import com.ai.assistance.operit.data.theme.script.ThemeAssetFormats
import kotlinx.serialization.descriptors.*
import kotlinx.serialization.json.*

/** 显式选择后一次替换，保留周围文本；候选绑定快照，不能套用到已变化的稿件。 */
data class ThemeSourceCompletion(
    val label: String,
    val detail: String,
    val start: Int,
    val end: Int,
    val replacement: String,
    val selectionStart: Int,
    val selectionEnd: Int,
    private val snapshot: String,
) {
    data class Edit(val text: String, val start: Int, val end: Int)
    fun apply(text: String, composing: Boolean): Edit? {
        if (composing || text != snapshot) return null
        return Edit(text.replaceRange(start, end, replacement), start + selectionStart, start + selectionEnd)
    }
}

object ThemeSourceCompletions {
    fun suggest(file: String, text: String, cursor: Int, assets: Map<String, String>): List<ThemeSourceCompletion> {
        if (!file.endsWith(".json") || cursor !in 0..text.length) return emptyList()
        val doc = ThemeJsonDocument.parse(text)
        val root = ThemeSourceSchema.root(file)
        fun options(path: ThemeJsonPath): List<String> {
            val typePath = path.dropLast(1) + "type"
            val nineSlice = path.lastOrNull() == "asset" && doc.nodes.any {
                it.path == typePath && (it.value as? JsonPrimitive)?.content == "nineSlice"
            }
            val candidates = if (nineSlice) assets.filterValues {
                ThemeAssetFormats.extension(it) in ThemeAssetFormats.bitmaps
            } else assets
            return ThemeSourceSchema.options(root, path, candidates)
        }
        val key = doc.keys.lastOrNull { cursor in it.start..it.end }
        if (key != null) {
            val parent = ThemeSourceSchema.descriptorAt(root, key.parent) ?: return emptyList()
            val used = doc.keys.filter { it.parent == key.parent && it !== key }.mapNotNull { it.name }.toSet()
            val names = when (parent.kind) {
                StructureKind.CLASS -> (0 until parent.elementsCount).map(parent::getElementName)
                    .filter { ThemeSourceSchema.offersField(key.parent, it) }
                StructureKind.MAP -> ThemeSourceSchema.allowedKeys(key.parent).orEmpty()
                else -> emptyList()
            }
            val insertion = key.name == null && text.substring(key.start, key.end).isBlank()
            val start = if (insertion) cursor else key.start
            val end = if (insertion) cursor else key.end
            val prefix = text.substring(start, cursor).removePrefix("\"").removeSuffix("\"")
            return names.filter { it !in used && it.startsWith(prefix, ignoreCase = true) }.map { name ->
                val path = key.parent + name
                val descriptor = requireNotNull(ThemeSourceSchema.descriptorAt(root, path))
                val rule = ThemeSourceSchema.rule(parent, name, path)
                val seed = options(path).firstOrNull()?.let { JsonPrimitive(it).toString() }
                    ?: ThemeSourceSchema.seed(descriptor, path, rule)
                val quoted = JsonPrimitive(name).toString()
                val replacement = if (key.hasColon) quoted else "$quoted: $seed"
                val valueStart = if (key.hasColon) replacement.length else quoted.length + 2
                val detail = listOf(descriptor.kind.toString(), rule.description()).filter { it.isNotEmpty() }.joinToString(" · ")
                ThemeSourceCompletion(name, detail, start, end, replacement, valueStart, replacement.length, text)
            }
        }
        val node = doc.nodes.lastOrNull { cursor in it.start..it.end && (it.value is JsonPrimitive || it.value == null) && it.path.isNotEmpty() } ?: return emptyList()
        val descriptor = ThemeSourceSchema.descriptorAt(root, node.path) ?: return emptyList()
        val choices = when (descriptor.kind) {
            PrimitiveKind.BOOLEAN -> listOf("true", "false")
            else -> options(node.path)
        }
        val prefix = text.substring(node.start, cursor).removePrefix("\"").removeSuffix("\"")
        return choices.filter { it.startsWith(prefix, ignoreCase = true) }.map { candidate ->
            val replacement = if (descriptor.kind == PrimitiveKind.STRING) JsonPrimitive(candidate).toString() else candidate
            ThemeSourceCompletion(candidate, node.path.display(), node.start, node.end, replacement, replacement.length, replacement.length, text)
        }
    }
}

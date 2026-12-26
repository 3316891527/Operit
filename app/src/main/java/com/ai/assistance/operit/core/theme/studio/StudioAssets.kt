package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import kotlinx.serialization.json.*

/** 命令逻辑不直接依赖 Android 解码器、文件授权或图片池。 */
internal interface StudioAssetPort {
    fun read(input: JsonObject, path: String, remainingBytes: Long): ByteArray
    fun describe(path: String, bytes: ByteArray, verify: Boolean): JsonObject
    fun display(action: String, project: String, revision: String, params: JsonObject, selected: List<StudioAsset>): JsonObject
}

internal data class StudioAsset(val id: String, val path: String, val bytes: ByteArray) {
    val extension = ThemeAssetFormats.extension(path)
    val kind = when (extension) {
        "gif" -> "animated"
        in ThemeAssetFormats.fonts -> "font"
        else -> "image"
    }
    val mime = when (extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "svg" -> "image/svg+xml"
        in ThemeAssetFormats.fonts -> "font/$extension"
        else -> "image/$extension"
    }

    fun metadata(port: StudioAssetPort, verify: Boolean = false) = buildJsonObject {
        put("asset_id", id); put("path", path); put("kind", kind); put("mime", mime)
        put("bytes", bytes.size)
        port.describe(path, bytes, verify).forEach { (key, value) -> put(key, value) }
    }
}

internal fun ThemeScriptBundle.asset(id: String): StudioAsset {
    val path = manifest.assets[id] ?: reject("INVALID_ARGUMENT", "Unknown project asset") { put("asset_id", id) }
    return StudioAsset(id, path, assets.getValue(path))
}

internal fun ThemeScriptManifest.allFolders(): Set<String> = buildSet {
    add("assets")
    fun parents(name: String) {
        var path = name
        while (path.startsWith("assets/")) {
            add(path); path = path.substringBeforeLast('/')
        }
    }
    studio.folders.forEach(::parents)
    (assets.values + entry).forEach { parents(it.substringBeforeLast('/')) }
}

internal object StudioAssets {
    val reads = setOf("asset_list", "asset_info", "asset_view", "font_sample")
    val writes = setOf("asset_import", "asset_replace", "asset_move", "asset_delete", "folder_edit")

    fun query(action: String, project: String, revision: String, params: JsonObject, draft: ThemeStudioDraft,
        scope: String, port: StudioAssetPort): JsonObject {
        val bundle = draft.bundle
        return when (action) {
            "asset_list" -> {
                val folder = params.text("folder") ?: "assets"
                val recursive = "recursive" !in params || params.flag("recursive")
                val folders = bundle.manifest.allFolders()
                if (folder !in folders) reject("INVALID_ARGUMENT", "Unknown folder")
                fun inside(path: String) = path.startsWith("$folder/") && (recursive || path.substringBeforeLast('/') == folder)
                val kind = params.text("kind")
                val query = params.text("query").orEmpty()
                val rows = bundle.manifest.assets.keys.map(bundle::asset).sortedBy { it.path }.filter {
                    inside(it.path) && (kind == null || kind == it.kind) &&
                        (it.id.contains(query, true) || it.path.contains(query, true))
                }.map { buildJsonObject { put("asset_id", it.id) } }
                val result = page(rows, params, "$scope:$project:$revision")
                buildJsonObject {
                    put("folders", folders.filter(::inside).sorted().strings())
                    result.forEach { (k,v) ->
                        if (k == "items") put("assets", JsonArray(v.jsonArray.map { item ->
                            bundle.asset(requireNotNull(item.jsonObject.text("asset_id"))).metadata(port)
                        })) else put(k, v)
                    }
                }
            }
            "asset_info" -> {
                val asset = bundle.asset(requireNotNull(params.text("asset_id")))
                val info = asset.metadata(port)
                buildJsonObject {
                    put("asset", info)
                    listOf("frames", "duration_ms", "font_metadata").forEach { key -> info[key]?.let { put(key, it) } }
                    if ("include_references" !in params || params.flag("include_references")) {
                        references(draft, asset.id).forEach { (k,v) -> put(k, v) }
                    }
                }
            }
            "asset_view", "font_sample" -> {
                val selected = params.getValue("asset_ids").jsonArray.map { bundle.asset(it.jsonPrimitive.content) }
                if (selected.size > 12) reject("RESOURCE_LIMIT", "At most 12 pictures per sheet")
                if (selected.any { (it.kind == "font") != (action == "font_sample") }) {
                    reject("INVALID_ARGUMENT", "Use font_sample for fonts and asset_view for images")
                }
                if (params.text("layout") == "filmstrip" && selected.single().extension != "gif" ||
                    "time_ms" in params && selected.single().extension != "gif") {
                    reject("INVALID_ARGUMENT", "Sampling requires a GIF")
                }
                port.display(action, project, revision, params, selected)
            }
            else -> reject("UNSUPPORTED_CAPABILITY", "Unknown asset query")
        }
    }

    /** 只将契约字段认作静态引用；JS 字面量只能提示风险，不能证明其他分支不会动态引用。 */
    fun references(draft: ThemeStudioDraft, id: String, resolved: Map<String, ThemeScriptAppearance> = emptyMap()): JsonObject {
        val bundle = draft.bundle
        val appearance = ThemeScriptContract.json.encodeToJsonElement(ThemeScriptAppearance.serializer(), bundle.manifest.appearance)
        val refs = mutableListOf<JsonObject>()
        var mode: String? = null
        fun visit(node: JsonElement, path: List<JsonPrimitive>) {
            when (node) {
                is JsonObject -> node.forEach { (key, item) -> visit(item, path + JsonPrimitive(key)) }
                is JsonArray -> node.forEachIndexed { i, item -> visit(item, path + JsonPrimitive(i)) }
                is JsonPrimitive -> if (node.isString && when (path.lastOrNull()?.content) {
                    "asset" -> node.content == id
                    "family" -> node.content == "asset:$id"
                    else -> false
                }) refs.add(buildJsonObject {
                    put("kind", if (mode == null) "manifest" else "resolved"); put("path", JsonArray(path))
                    mode?.let { put("mode", it) }
                })
            }
        }
        visit(appearance, listOf(JsonPrimitive("appearance")))
        for ((name, value) in resolved) {
            mode = name
            visit(ThemeScriptContract.json.encodeToJsonElement(ThemeScriptAppearance.serializer(), value), emptyList())
        }
        val dynamic = bundle.source != ThemeScriptDefaults.SOURCE || StudioSources.pending(draft).isNotEmpty()
        if (dynamic && listOf('"', '\'', '`').any { mark ->
            bundle.source.contains("$mark$id$mark") || bundle.source.contains("${mark}asset:$id$mark")
        }) refs.add(buildJsonObject { put("kind", "js_literal"); put("file", bundle.manifest.entry) })
        return buildJsonObject {
            put("references", JsonArray(refs))
            put("usage", when { refs.isNotEmpty() -> "used"; dynamic -> "unknown"; else -> "unused" })
            if (dynamic) put("warnings", listOf("DYNAMIC_REFERENCES_UNKNOWN").strings())
        }
    }
}

@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceSchema
import kotlinx.serialization.descriptors.*
import kotlinx.serialization.json.*
import java.security.MessageDigest

internal data class StudioEnvironment(
    val chatId: String?,
    val cardId: String?,
    val actions: Set<String>,
    val modelImages: Boolean,
    val chatImages: Boolean,
    val presets: Set<String>,
    val settings: () -> ThemeScriptSettings,
    val scenes: Set<String> = emptySet(),
    val inputs: Set<String> = emptySet(),
    val authorizeStep: ((String, JsonObject) -> Boolean)? = null,
)

internal fun fingerprint(vararg parts: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(parts.toList().strings().toString().toByteArray())
    return bytes.joinToString("") { (256 + (it.toInt() and 255)).toString(16).substring(1) }
}

/** 游标仅用于定位，不是授权凭证。权限过滤在生成 items 之前完成。 */
internal fun page(items: List<JsonObject>, params: JsonObject, scope: String): JsonObject = buildJsonObject {
    val limit = params.number("limit") ?: 20
    val stamp = fingerprint(scope, JsonObject(params - "cursor").toString(), JsonArray(items).toString())
    val start = params.text("cursor")?.let { cursor ->
        val offset = cursor.substringBefore(':').toIntOrNull()
        if (offset == null || offset !in items.indices || cursor != "$offset:$stamp") {
            reject("CURSOR_STALE", "Restart this query")
        }
        offset
    } ?: 0
    val end = minOf(start + limit, items.size)
    put("items", JsonArray(items.subList(start, end)))
    put("complete", end == items.size)
    if (end < items.size) put("next_cursor", "$end:$stamp")
}

internal object StudioInspector {
    private fun fields(params: JsonObject): List<JsonObject> {
        val file = params.text("file") ?: "theme.json"
        val path = params["path"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
        val root = when (file) {
            "theme.json" -> ThemeSourceSchema.appearance
            "manifest.json" -> ThemeSourceSchema.manifest
            else -> ThemeScriptContext.serializer().descriptor
        }
        val owner = ThemeSourceSchema.descriptorAt(root, path) ?: reject("UNKNOWN_FIELD", "Unknown path")
        fun field(name: String, child: SerialDescriptor) = buildJsonObject {
            val rule = ThemeSourceSchema.rule(owner, name, path + name)
            put("id", name); put("kind", child.kind.toString()); put("nullable", child.isNullable)
            put("constraint", rule.description()); put("unit", rule.unit)
            put("readonly", file.endsWith(".js"))
            put("choices", ThemeSourceSchema.options(root, path + name, emptyMap()).strings())
        }
        return when (owner.kind) {
            StructureKind.CLASS -> (0 until owner.elementsCount)
                .filter { ThemeSourceSchema.offersField(path, owner.getElementName(it)) }
                .map { field(owner.getElementName(it), owner.getElementDescriptor(it)) }
            StructureKind.MAP -> (ThemeSourceSchema.allowedKeys(path) ?: listOf("*")).map { field(it, owner.getElementDescriptor(1)) }
            StructureKind.LIST -> listOf(field("[]", owner.getElementDescriptor(0)))
            else -> {
                val parent = requireNotNull(ThemeSourceSchema.descriptorAt(root, path.dropLast(1)))
                listOf(buildJsonObject {
                    put("id", path.last()); put("kind", owner.kind.toString())
                    put("constraint", ThemeSourceSchema.rule(parent, path.last(), path).description())
                    put("choices", ThemeSourceSchema.options(root, path, emptyMap()).strings())
                })
            }
        }
    }

    fun inspect(params: JsonObject, env: StudioEnvironment): JsonObject {
        val topic = params.text("topic") ?: "overview"
        val limits = buildJsonObject {
            ThemeResourceLimit.entries.forEach { limit ->
                put(limit.name.replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase(), limit.maximum)
            }
            put("request_bytes", StudioProtocol.MAX_REQUEST_BYTES)
            put("page_items", 50); put("batch_steps", 16); put("text_bytes", 16 * 1024)
            put("gallery_items", 12); put("frames", 12); put("font_ids", 4); put("image_edge_px", 1440)
            put("preview_pixels", 6_000_000); put("preview_edge_px", 4096)
            put("width_dp", buildJsonArray { add(240); add(1600) }); put("height_dp", buildJsonArray { add(320); add(2400) })
            put("density", buildJsonArray { add(0.5); add(6) }); put("font_scale", buildJsonArray { add(0.5); add(3) })
            put("gif_preview_pixels", 8_000_000); put("font_sample_rows", 32); put("font_sample_pages", 4)
            put("font_sample_text_utf16", 256); put("font_sample_max_sp", 96)
        }
        fun item(id: String, kind: String) = buildJsonObject { put("id", id); put("kind", kind) }
        val rows = when (topic) {
            "overview" -> env.actions.map { item(it, "action") }
            "targets" -> buildList {
                fun addTargets(kind: String, ids: Set<String>) = ids.forEach { id ->
                    add(buildJsonObject {
                        put("id", id); put("kind", kind); put("compatibility_only", id in ThemeScriptContract.retiredPageIds)
                        put("writable", id !in ThemeScriptContract.retiredPageIds); put("capturable", env.scenes.any { id in StudioScene.targets[it].orEmpty() })
                    })
                }
                addTargets("surfaces", ThemeScriptContract.surfaceIds)
                addTargets("icons", ThemeScriptContract.iconIds)
                addTargets("textStyles", ThemeStyleTargets.textIds)
                addTargets("palette", ThemeScriptContract.colorTokens)
            }
            "fields" -> fields(params)
            "scenes" -> env.scenes.map(StudioScene::describe)
            "presets" -> env.presets.map { item(it, "preset") }
            "settings" -> with(env.settings()) {
                strings.keys.map { item(it, "string") } + booleans.keys.map { item(it, "boolean") } +
                    ints.keys.map { item(it, "integer") } + floats.keys.map { item(it, "float") }
            }
            "examples" -> env.actions.map { action -> buildJsonObject {
                put("id", action); put("example", StudioProtocol.actions.getValue(action).jsonObject.getValue("example"))
            } }
            "formats" -> ThemeAssetFormats.resources.map { ext -> buildJsonObject {
                put("id", ext); put("kind", if (ext in ThemeAssetFormats.fonts) "font" else "image")
                put("nine_slice", ext in ThemeAssetFormats.bitmaps)
            } }
            "limits" -> limits.map { (name, value) -> buildJsonObject { put("id", name); put("maximum", value) } }
            else -> reject("INVALID_ARGUMENT", "Unsupported topic")
        }
        val query = params.text("query").orEmpty()
        val target = params.text("target")
        val filtered = rows.filter { it.toString().contains(query, true) && (target == null || it.text("id") == target) }
        val context = fingerprint(env.chatId.orEmpty(), env.cardId.orEmpty(), env.actions.strings().toString())
        return buildJsonObject {
            put("script_api_version", ThemeScriptContract.API_VERSION); put("topic", topic)
            putJsonObject("capabilities") {
                put("actions", env.actions.strings()); put("model_images", env.modelImages)
                put("chat_images", env.chatImages); put("native_preview", env.scenes.isNotEmpty())
                put("limits", limits)
                put("source_inputs", (env.inputs - "image").strings())
                put("asset_inputs", env.inputs.strings())
                if (topic == "overview" && "attachment" in env.inputs) {
                    put("attachments", StudioOriginals.describe(env.chatId, env.cardId))
                }
                if ("project_export" in env.actions) put("output_kinds", listOf("artifact", "content").strings())
                put("rollback_days", 7)
                put("batch_checks", (if ("validate" in env.actions) listOf("static", "full") else listOf("static")).strings())
                put("save_destinations", listOf("private", "studio").strings())
            }
            page(filtered, params, context).forEach { (k, v) -> put(k, v) }
        }
    }
}

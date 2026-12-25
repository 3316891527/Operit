package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import kotlinx.serialization.json.*

/** 文本定位使用上一步的原文，清单映射与外观引用只在最终候选上交叉检查。 */
internal object StudioBatch {
    private data class Step(val action: String, val params: JsonObject)
    private val sources = setOf("source_write", "source_patch")

    fun run(initial: ThemeStudioDraft, action: String, args: JsonObject, port: StudioAssetPort,
        load: (JsonObject) -> String): SourceEdit {
        val batch = action == "batch_edit"
        val dry = !batch && args.flag("dry_run")
        if (batch && args.text("check") == "full") reject("UNSUPPORTED_CAPABILITY", "Full validation requires a native host")
        val steps = if (batch) args.getValue("steps").jsonArray.map { step ->
            Step(requireNotNull(step.jsonObject.text("action")), step.jsonObject.getValue("params").jsonObject)
        } else listOf(Step(action, args))
        val targets = steps.filter { it.action in sources }.map { it.params.text("file") }.toSet()
        val editsAssets = steps.any { it.action in StudioAssets.writes }
        if ("manifest.json" in targets && (editsAssets || "theme.json" in targets)) {
            reject("VIEW_CONFLICT", "Edit either manifest or mapped files in one batch")
        }
        if (StudioSources.pending(initial).isNotEmpty() && !dry) reject("SOURCE_PENDING", "Repair pending buffers first")
        val assets = StudioAssetEdit(initial, port)
        val results = mutableListOf<JsonObject>()
        val raw = linkedMapOf<String, String>()
        val positions = mutableMapOf<String, Int>()
        var draft = initial
        var index = 0
        fun failed(failure: StudioFailure): Nothing = throw if (batch) failure.at("step_index", index) else failure
        fun validateSource(key: String) {
            index = positions.getValue(key)
            val file = if (key == "entry") draft.bundle.manifest.entry else key
            draft = StudioSources.edit(draft, buildJsonObject {
                put("file", file); put("text", raw.getValue(key))
            }, load).draft
        }
        try {
            for ((i, step) in steps.withIndex()) {
                index = i
                val body = step.params
                val data = when (step.action) {
                    in StudioAssets.writes -> {
                        val result = assets.apply(draft, step.action, body)
                        draft = assets.snapshot(draft)
                        result
                    }
                    in sources -> {
                        val file = requireNotNull(body.text("file"))
                        val key = if (file == draft.bundle.manifest.entry) "entry" else file
                        val old = raw[key] ?: StudioSources.text(draft, file)
                        val updated = when {
                            step.action == "source_patch" -> StudioPatch.apply(file, old, body.getValue("edits").jsonArray)
                            "from" in body -> load(body.getValue("from").jsonObject)
                            else -> requireNotNull(body.text("text"))
                        }
                        StudioSources.budget(file).check(updated.toByteArray().size.toLong())
                        raw[key] = updated; positions[key] = i
                        if (key == "manifest.json") {
                            validateSource(key)
                            raw.remove(key)
                        }
                        buildJsonObject { put("file", file); put("changed", old != updated) }
                    }
                    else -> reject("INVALID_ARGUMENT", "Not a batch operation")
                }
                results.add(JsonObject(data + ("action" to JsonPrimitive(step.action))))
            }
            if ("theme.json" in raw) validateSource("theme.json")
            if ("entry" in raw) validateSource("entry")
            val deletion = if (assets.deleting.isNotEmpty()) {
                index = steps.indexOfLast { it.action == "asset_delete" }
                assets.confirmDeletes(draft, dry)
            } else JsonObject(emptyMap())
            if (dry) return SourceEdit(initial, JsonObject(deletion + mapOf("changed" to JsonPrimitive(false), "dry_run" to JsonPrimitive(true))))
            if (editsAssets) index = steps.indexOfLast { it.action in StudioAssets.writes }
            val checked = assets.verify(draft)
            val old = initial.bundle
            val next = draft.bundle
            val fileNames = setOf("theme.json", "manifest.json", old.manifest.entry, next.manifest.entry)
            val changedFiles = fileNames.filter { name ->
                if (name.endsWith(".js") && old.manifest.entry != next.manifest.entry) true
                else StudioSources.text(initial, name) != StudioSources.text(draft, name)
            }
            val changes = assets.affected.filter { id ->
                val a = old.manifest.assets[id]; val b = next.manifest.assets[id]
                a != b || a != null && !old.assets.getValue(a).contentEquals(next.assets.getValue(a))
            }
            val changed = changedFiles.isNotEmpty() || changes.isNotEmpty()
            val output = buildJsonObject {
                if (batch) put("results", JsonArray(results)) else results.single().forEach { (k,v) -> put(k,v) }
                put("changed", changed); put("valid", true); put("changed_files", changedFiles.strings())
                put("changed_assets", changes.strings()); put("diagnostics", JsonArray(emptyList()))
                if (action == "asset_import") put("assets", JsonArray(checked.values.toList()))
                if (action == "asset_replace") {
                    val id = requireNotNull(args.text("asset_id"))
                    put("asset", checked.getValue(id)); StudioAssets.references(draft, id).forEach { (k,v) -> put(k,v) }
                }
                deletion.forEach { (k,v) -> put(k,v) }
                putJsonObject("budget") {
                    put("asset_count", next.manifest.assets.size); put("asset_bytes", next.assets.values.sumOf { it.size.toLong() })
                    put("maximum_bytes", ThemeScriptContract.MAX_BUNDLE_BYTES)
                }
            }
            return SourceEdit(if (changed) draft else initial, output)
        } catch (e: StudioFailure) { failed(e) }
        catch (e: ThemeResourceLimitException) { failed(StudioSources.limitFailure(e)) }
        catch (e: ThemeContractException) { failed(StudioFailure("SOURCE_INVALID", e.reason.take(256), buildJsonObject { put("path", e.path.strings()) })) }
        catch (e: IllegalArgumentException) { failed(StudioFailure("SOURCE_INVALID", "Invalid project resource")) }
        catch (e: org.xmlpull.v1.XmlPullParserException) { failed(StudioFailure("SOURCE_INVALID", "Invalid SVG document")) }
    }
}

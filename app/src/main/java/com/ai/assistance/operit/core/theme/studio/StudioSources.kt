package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.script.authoring.*
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import com.ai.assistance.operit.data.theme.studio.ThemeStudioSourceBuffer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

internal data class SourceEdit(val draft: ThemeStudioDraft, val output: JsonObject)

/** 两个 JSON 视图只有一份权威清单；待修原文永远不替换可执行资源束。 */
internal object StudioSources {
    private val json = Json(ThemeScriptContract.json) { prettyPrint = true }
    private const val THEME = "theme.json"
    private const val MANIFEST = "manifest.json"
    private const val PAGE_BYTES = 16 * 1024
    private val jsonFiles = setOf(THEME, MANIFEST)

    fun canonical(bundle: ThemeScriptBundle, file: String) = canonical(bundle.manifest, bundle.source, file)

    fun canonical(manifest: ThemeScriptManifest, source: String, file: String): String = when (file) {
        THEME -> json.encodeToString(manifest.appearance)
        MANIFEST -> json.encodeToString(manifest)
        manifest.entry -> source
        else -> reject("INVALID_ARGUMENT", "File is not a project source")
    }

    fun budget(file: String): ThemeResourceLimit = when (file) {
        THEME -> ThemeResourceLimit.ResultBytes
        MANIFEST -> ThemeResourceLimit.ManifestBytes
        else -> ThemeResourceLimit.SourceBytes
    }

    fun limitFailure(e: ThemeResourceLimitException) = StudioFailure("RESOURCE_LIMIT", e.budget.reason, buildJsonObject {
        put("budget", e.budget.name); put("maximum", e.maximum); put("used", e.used); put("incoming", e.incoming)
    })

    fun text(draft: ThemeStudioDraft, file: String): String {
        val current = canonical(draft.bundle, file)
        val buffer = draft.sources[file] ?: return current
        return if (buffer.pending || buffer.canonical == current) buffer.text else current
    }

    private fun files(draft: ThemeStudioDraft) = jsonFiles + draft.bundle.manifest.entry
    fun pending(draft: ThemeStudioDraft) = draft.sources.filterValues { it.pending }.keys
    fun list(draft: ThemeStudioDraft) = buildJsonObject {
        put("entry", draft.bundle.manifest.entry)
        putJsonArray("files") {
            files(draft).forEach { file -> addJsonObject {
                val source = text(draft, file)
                put("file", file); put("kind", if (file in jsonFiles) "json" else "js")
                put("bytes", source.toByteArray().size); put("lines", StudioPatch.lines(source).size)
                put("pending", file in pending(draft))
                put("canonical_changed", draft.sources[file]?.let { it.canonical != canonical(draft.bundle, file) } == true)
                if (file == THEME) put("maps_to", "manifest.json#/appearance")
            } }
        }
    }

    fun read(draft: ThemeStudioDraft, args: JsonObject, scope: String): JsonObject = buildJsonObject {
        val file = requireNotNull(args.text("file"))
        val view = args.text("view") ?: "text"
        val raw = if (view == "canonical") canonical(draft.bundle, file) else text(draft, file)
        put("file", file); put("view", view); put("pending", file in pending(draft))
        put("canonical_changed", draft.sources[file]?.let { it.canonical != canonical(draft.bundle, file) } == true)
        if (view == "value") {
            if (file !in jsonFiles || listOf("cursor", "start_line", "end_line").any { it in args }) {
                reject("INVALID_ARGUMENT", "Read a JSON value by path only")
            }
            val doc = ThemeJsonDocument.parse(raw)
            doc.failure?.let { throw sourceFailure(file, raw, it) }
            val value = StudioPatch.value(doc.requireRoot(), args["path"]?.jsonArray ?: JsonArray(emptyList()))
            val bytes = value.toString().toByteArray().size
            if (bytes > PAGE_BYTES) reject("RESOURCE_LIMIT", "Select a smaller subtree or use text pages")
            put("bytes", bytes); put("value", value); put("complete", true)
            return@buildJsonObject
        }
        val cursor = args.text("cursor")
        val offsets = if (cursor != null) {
            val pieces = cursor.split(':', limit = 3)
            val start = pieces.first().toIntOrNull()
            val end = pieces.getOrNull(1)?.toIntOrNull()
            if (start == null || end == null || start !in 0 until end || end > raw.length ||
                pieces.getOrNull(2) != fingerprint(scope, file, view, raw, "$start:$end")) {
                reject("CURSOR_STALE", "Source or query changed")
            }
            start until end
        } else StudioPatch.range(raw, args.number("start_line"), args.number("end_line"))
        val stop = offsets.last + 1
        var end = offsets.first
        var size = 0
        while (end < stop) {
            val cp = raw.codePointAt(end)
            val count = when { cp < 128 -> 1; cp < 2048 -> 2; cp < 65536 -> 3; else -> 4 }
            if (size + count > PAGE_BYTES) break
            size += count; end += Character.charCount(cp)
        }
        put("text", raw.substring(offsets.first, end)); put("bytes", size); put("complete", end == stop)
        putJsonObject("range") { put("start_utf16", offsets.first); put("end_utf16_exclusive", end) }
        if (end < stop) put("next_cursor", "$end:$stop:" + fingerprint(scope, file, view, raw, "$end:$stop"))
    }

    /** 人工工作室与命令端共用同一份转换和编译逻辑。只有人工入口允许按原有规则重排资源映射。 */
    fun synchronize(current: ThemeScriptBundle, file: String, raw: String, manual: Boolean): ThemeScriptBundle {
        val manifest = current.manifest
        val updated = when (file) {
            THEME -> current.copy(manifest = manifest.copy(appearance = ThemeScriptContract.decodeResult(raw, manifest)))
            MANIFEST -> {
                val next = ThemeScriptContract.decodeManifest(raw)
                if (!manual && next.assets != manifest.assets) reject("VIEW_CONFLICT", "Use asset operations to change resources")
                val bytes = next.assets.map { (id, path) ->
                    val original = manifest.assets[id] ?: throw ThemeContractException(listOf("assets", id), "Import the resource before declaring its ID")
                    path to current.assets.getValue(original)
                }.toMap()
                current.copy(manifest = next, assets = bytes)
            }
            manifest.entry -> {
                ThemeScriptResolver.checkSyntax(raw, file)
                current.copy(source = raw)
            }
            else -> reject("INVALID_ARGUMENT", "File is not a project source")
        }
        ThemeScriptBundleStore.validate(updated)
        return updated
    }

    private fun sourceFailure(file: String, raw: String, error: Exception): StudioFailure {
        val js = error is ThemeScriptFailure
        val diag = if (error is ThemeScriptFailure) error.diagnostic else ThemeJsonDocument.parse(raw).diagnostic(file, error)
        val code = if (js) "JS_COMPILE" else "SOURCE_INVALID"
        return StudioFailure(code, "Source validation failed", buildJsonObject {
            put("valid", false)
            putJsonArray("diagnostics") { addJsonObject {
                put("severity", "error"); put("code", code); put("file", file)
                put("stage", when { js -> "compile"; error is ThemeJsonSyntaxException -> "parse"; else -> "schema" })
                put("message", diag.reason.take(512)); put("path", diag.path.strings())
                diag.line?.let { put("line", it) }; diag.column?.let { put("column", it) }
            } }
        })
    }

    fun edit(draft: ThemeStudioDraft, args: JsonObject, load: (JsonObject) -> String): SourceEdit {
        val file = requireNotNull(args.text("file"))
        val previous = text(draft, file)
        val other = pending(draft) - file
        if (file in jsonFiles && other.any { it in jsonFiles }) reject("VIEW_CONFLICT", "Repair the other JSON view first")
        val edits = args["edits"]?.jsonArray
        val raw = when {
            edits != null -> StudioPatch.apply(file, previous, edits)
            "from" in args -> load(args.getValue("from").jsonObject)
            else -> requireNotNull(args.text("text"))
        }
        val old = draft.bundle
        var problem: StudioFailure? = null
        val updated = try {
            budget(file).check(raw.toByteArray().size.toLong())
            synchronize(old, file, raw, manual = false)
        } catch (e: ThemeResourceLimitException) {
            throw limitFailure(e)
        } catch (e: StudioFailure) {
            throw e
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (e !is ThemeScriptFailure && e !is ThemeContractException && e !is ThemeJsonSyntaxException) throw e
            val failure = sourceFailure(file, raw, e)
            val illegalPath = e is ThemeContractException && (e.path.firstOrNull() in setOf("assets", "entry") || e.path.take(2) == listOf("studio", "folders"))
            if (!args.flag("keep_invalid") || illegalPath) throw failure
            problem = failure
            old
        }
        if (old.manifest.entry != updated.manifest.entry && old.manifest.entry in other) {
            reject("VIEW_CONFLICT", "Repair the entry before renaming it")
        }
        val buffers = draft.sources.toMutableMap()
        if (updated.manifest.entry != old.manifest.entry) buffers.remove(old.manifest.entry)
        val canonical = canonical(updated, file)
        if (problem != null || raw != canonical) buffers[file] = ThemeStudioSourceBuffer(canonical, raw, problem != null)
        else buffers.remove(file)
        val next = ThemeStudioDraft(updated, draft.sourceFile.takeUnless { it == old.manifest.entry } ?: updated.manifest.entry, buffers)
        val changed = (files(draft) + files(next)).filter { name ->
            name !in files(draft) || name !in files(next) || text(draft, name) != text(next, name) ||
                (name in pending(draft)) != (name in pending(next))
        }
        val pending = pending(next)
        val output = buildJsonObject {
            put("changed_files", changed.strings()); put("changed", changed.isNotEmpty())
            put("pending_files", pending.strings()); put("source_state", if (pending.isEmpty()) "synced" else "pending")
            put("valid", pending.isEmpty()); put("diagnostics", problem?.details?.get("diagnostics") ?: JsonArray(emptyList()))
            if (edits != null) {
                put("applied_edits", edits.size)
                put("changed_paths", JsonArray(edits.filterNot { it.jsonObject.text("op") == "test" }.mapNotNull { it.jsonObject["path"] }.distinct()))
            }
        }
        return SourceEdit(if (changed.isEmpty()) draft else next, output)
    }
}

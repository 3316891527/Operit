package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import java.util.UUID
import kotlinx.serialization.json.*

/** 暂存仅改变副本内的路径映射。文件内容按需加载，不会移动或删除来源文件。 */
internal class StudioAssetEdit(initial: ThemeStudioDraft, private val port: StudioAssetPort) {
    private val paths = initial.bundle.manifest.assets.toMutableMap()
    private val files = initial.bundle.assets.toMutableMap()
    private val folders = initial.bundle.manifest.studio.folders.toMutableSet()
    private var entry = initial.bundle.manifest.entry
    val affected = linkedSetOf<String>()
    val validateIds = linkedSetOf<String>()
    val deleting = linkedSetOf<String>()
    private val moves = mutableListOf<JsonObject>()

    private fun occupied(path: String) = path == entry || path in paths.values || path in folders
    private fun ensureNewPath(path: String) {
        if (occupied(path) || (paths.values + entry).any { it.startsWith("$path/") || path.startsWith("$it/") } ||
            folders.any { it.startsWith("$path/") }) reject("ASSET_EXISTS", "Path conflicts with a project entry")
    }

    private fun parentFolders(path: String) {
        var parent = path.substringBeforeLast('/')
        while (parent.startsWith("assets/")) {
            folders.add(parent); parent = parent.substringBeforeLast('/')
        }
        if (folders.size > 96) reject("RESOURCE_LIMIT", "Too many folders")
    }

    private fun checkFile(path: String) {
        if (!ThemeAssetPaths.isFile(path) || ThemeAssetFormats.extension(path) !in ThemeAssetFormats.resources) {
            reject("INVALID_ARGUMENT", "Unsupported asset path or extension")
        }
    }

    private fun load(path: String, input: JsonObject, replacing: Boolean): ByteArray {
        val used = files.values.sumOf { it.size.toLong() } - (if (replacing) files.getValue(path).size else 0)
        val bytes = port.read(input, path, ThemeResourceLimit.BundleBytes.maximum - used)
        ThemeResourceLimit.BundleBytes.check(bytes.size.toLong(), used)
        return bytes
    }

    private fun record(from: String, to: String) {
        moves.add(buildJsonObject { put("old_path", from); put("path", to) })
    }

    private fun rename(id: String, path: String) {
        val old = paths.getValue(id)
        if (old == path) return
        checkFile(path); ensureNewPath(path)
        paths[id] = path
        files[path] = files.getValue(old)
        if (old !in paths.values) files.remove(old)
        parentFolders(path); affected.add(id); validateIds.add(id); record(old, path)
    }

    private fun folder(args: JsonObject, draft: ThemeStudioDraft) {
        val path = requireNotNull(args.text("path"))
        if (!ThemeAssetPaths.isFolder(path)) reject("INVALID_ARGUMENT", "Cannot change root or invalid folder")
        val known = draft.bundle.manifest.allFolders()
        if (args.text("op") != "create" && path !in known) reject("INVALID_ARGUMENT", "Unknown folder")
        when (args.text("op")) {
            "create" -> {
                ensureNewPath(path); parentFolders(path); folders.add(path)
            }
            "delete" -> {
                if ((paths.values + folders + entry).any { it.startsWith("$path/") }) reject("ASSET_IN_USE", "Folder is not empty")
                folders.remove(path)
            }
            "move" -> {
                val to = requireNotNull(args.text("to"))
                if (!ThemeAssetPaths.isFolder(to) || to.startsWith("$path/")) reject("INVALID_ARGUMENT", "Invalid folder destination")
                ensureNewPath(to)
                val updated = folders.map { if (it == path || it.startsWith("$path/")) to + it.removePrefix(path) else it }
                if (updated.any { !ThemeAssetPaths.isFolder(it) }) reject("INVALID_ARGUMENT", "Invalid child folder")
                folders.clear(); folders.addAll(updated); folders.add(to); parentFolders(to)
                if (entry.startsWith("$path/")) {
                    val old = entry; entry = to + old.removePrefix(path); record(old, entry)
                }
                paths.toMap().filterValues { it.startsWith("$path/") }.forEach { (id, old) -> rename(id, to + old.removePrefix(path)) }
                record(path, to)
            }
        }
    }

    fun apply(draft: ThemeStudioDraft, action: String, args: JsonObject): JsonObject {
        val ids = mutableListOf<String>()
        val beforeMoves = moves.size
        val manifest = draft.bundle.manifest
        when (action) {
            "asset_import" -> {
                val items = args.getValue("items").jsonArray.map { it.jsonObject }
                ThemeResourceLimit.AssetCount.check(items.size.toLong(), paths.size.toLong())
                items.forEach { row ->
                    val id = row.text("asset_id") ?: "asset_" + UUID.randomUUID().toString().replace("-", "")
                    val path = requireNotNull(row.text("path"))
                    if (id in paths || id in deleting) reject("ASSET_EXISTS", "Asset ID already used")
                    checkFile(path); ensureNewPath(path); parentFolders(path)
                    paths[id] = path; ids.add(id)
                }
                items.forEachIndexed { i, row ->
                    val id = ids[i]; val path = paths.getValue(id)
                    files[path] = load(path, row.getValue("from").jsonObject, false)
                    affected.add(id); validateIds.add(id)
                }
            }
            "asset_move", "asset_replace" -> {
                val id = requireNotNull(args.text("asset_id"))
                val path = paths[id] ?: reject("INVALID_ARGUMENT", "Unknown asset ID")
                if (action == "asset_move") rename(id, requireNotNull(args.text("path"))) else {
                    if (paths.values.count { it == path } != 1) reject("VIEW_CONFLICT", "Move shared file before replacing")
                    val bytes = load(path, args.getValue("from").jsonObject, true)
                    if (!bytes.contentEquals(files[path])) { files[path] = bytes; affected.add(id) }
                    validateIds.add(id)
                }
                ids.add(id)
            }
            "asset_delete" -> args.getValue("asset_ids").jsonArray.forEach { value ->
                val id = value.jsonPrimitive.content
                val path = paths.remove(id) ?: reject("INVALID_ARGUMENT", "Unknown asset ID")
                if (path !in paths.values) files.remove(path)
                deleting.add(id); affected.add(id); validateIds.remove(id); ids.add(id)
            }
            "folder_edit" -> folder(args, draft)
            else -> reject("INVALID_ARGUMENT", "Unsupported asset operation")
        }
        return buildJsonObject {
            when (action) {
                "asset_import" -> put("asset_ids", ids.strings())
                "asset_delete" -> put("removed_ids", ids.strings())
                "asset_move", "asset_replace" -> {
                    put("asset_id", ids.single()); put("path", paths.getValue(ids.single()))
                    if (action == "asset_move") put("old_path", manifest.assets.getValue(ids.single()))
                }
                "folder_edit" -> {
                    put("folders", folders.sorted().strings()); put("moved_paths", JsonArray(moves.drop(beforeMoves))); put("entry", entry)
                }
            }
        }
    }

    fun snapshot(base: ThemeStudioDraft): ThemeStudioDraft {
        val old = base.bundle.manifest
        val next = old.copy(assets = paths.toMap(), entry = entry, studio = old.studio.copy(folders = folders.toList()))
        val sources = base.sources.mapKeys { (key, _) -> if (key == old.entry) entry else key }
        return base.copy(bundle = base.bundle.copy(manifest = next, assets = files.toMap()), sources = sources,
            sourceFile = if (base.sourceFile == old.entry) entry else base.sourceFile)
    }

    fun confirmDeletes(draft: ThemeStudioDraft, dryRun: Boolean, allowUnknown: Boolean): JsonObject {
        val references = deleting.map { id -> JsonObject(StudioAssets.references(draft, id) + ("asset_id" to JsonPrimitive(id))) }
        val blockers = references.filterNot { it.text("usage") == "unused" }
        if (blockers.any { !allowUnknown || it.text("usage") != "unknown" } && !dryRun) reject("ASSET_IN_USE", "Remove references or resolve dynamic use before deleting") {
            put("blockers", JsonArray(blockers))
        }
        return buildJsonObject {
            put("blockers", JsonArray(if (dryRun) blockers else emptyList())); put("usage", JsonArray(references))
            if (!dryRun && blockers.isNotEmpty()) put("dynamic_risks", JsonArray(blockers))
            if (dryRun) { put("removed_ids", JsonArray(emptyList())); put("planned_ids", deleting.strings()) }
        }
    }

    fun verify(draft: ThemeStudioDraft): Map<String, JsonObject> {
        ThemeScriptBundleStore.validate(draft.bundle)
        return validateIds.associateWith { id -> draft.bundle.asset(id).metadata(port, verify = true) }
    }
}

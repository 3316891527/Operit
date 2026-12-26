package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.studio.*
import java.util.UUID
import kotlinx.serialization.json.*

internal data class StudioBinding(
    val type: String, val id: String, val targetRevision: String, val studioRevision: String,
    val appliedAvailable: Boolean,
    val editors: StudioEditorStatus = StudioEditorStatus(),
) {
    init { require(type in setOf("card", "group") && id.isNotBlank()) }
    fun target() = buildJsonObject { put("target_type", type); put("target_id", id) }
}

internal interface StudioProjectHost {
    suspend fun resolve(type: String, id: String?): StudioBinding
    fun open(target: StudioBinding, params: JsonObject): ThemeStudioDraft
    fun source(input: JsonObject): String
}

/** 外部目标仅在打开或克隆时解析 current。其他操作从私有索引取出已绑定的明确角色。 */
internal class StudioProjects(
    private val vault: StudioVault,
    private val host: StudioProjectHost,
    private val scope: String,
    private val assetPort: StudioAssetPort? = null,
    private val debug: StudioDebug? = null,
    private val preview: StudioPreviewPort? = null,
    private val delivery: StudioDeliveryPort? = null,
) {
    companion object {
        val deliveries = setOf("project_stage", "project_apply", "project_rollback", "project_export")
        val actions = deliveries + setOf("project_import", "project_list", "project_open", "project_show", "project_clone", "project_save", "project_delete",
            "source_list", "source_read", "source_write", "source_patch", "history_list", "history_restore", "history_diff", "batch_edit", "validate", "resolve", "preview") + StudioAssets.reads + StudioAssets.writes
        private const val ARCHIVE_MS = 7 * 24 * 60 * 60 * 1000L
        private fun id() = UUID.randomUUID().toString()
    }

    private fun signature(value: JsonElement): JsonElement = when (value) {
        is JsonObject -> JsonObject(value.toSortedMap().mapValues { signature(it.value) })
        is JsonArray -> JsonArray(value.map(::signature))
        else -> value
    }

    private fun summary(project: StudioProject, draft: ThemeStudioDraft, target: StudioBinding) = buildJsonObject {
        val pending = StudioSources.pending(draft)
        put("project_id", project.id); put("revision", project.head.revision); put("name", project.name)
        put("origin", project.origin); put("target", target.target()); put("entry", draft.bundle.manifest.entry)
        put("target_revision", target.targetRevision); put("studio_revision", target.studioRevision)
        put("target_changed", target.targetRevision != project.openedTargetRevision)
        put("source_state", if (pending.isEmpty()) "synced" else "pending"); put("pending_files", pending.strings())
        put("dirty", project.saved != project.head.revision); put("archived", project.archivedUntil != null)
        project.saved?.let { put("saved_revision", it) }
        put("updated_at", project.nodes.last().timestamp)
        put("can_undo", project.nodes.any { it.revision == project.head.parent })
        put("can_redo", project.head.kind == "restore" && project.nodes.any { it.revision == project.head.parent })
    }

    private fun history(project: StudioProject, params: JsonObject): JsonObject {
        val kind = params.text("kind")
        val rows = project.nodes.asReversed().filter { kind == null || it.kind == kind }.map { node -> buildJsonObject {
            put("revision", node.revision); node.parent?.let { put("parent", it) }; put("kind", node.kind)
            node.checkpointId?.let { put("checkpoint_id", it) }
            node.label?.let { put("label", it) }; put("created_at", node.timestamp); put("restorable", true)
            put("changed_files", node.files.strings()); put("changed_asset_ids", node.assets.strings())
        } }
        return page(rows, params, "$scope:${project.id}:${project.head.revision}").renameItems("entries")
    }

    private fun JsonObject.renameItems(name: String) = JsonObject((this - "items") + (name to getValue("items")))

    private fun outputs() = delivery ?: reject("UNSUPPORTED_CAPABILITY", "Delivery host not installed")
    private fun debugger() = debug ?: reject("UNSUPPORTED_CAPABILITY", "Native script runtime not installed")

    private data class Inspection(
        val project: StudioProject, val target: StudioBinding, val draft: ThemeStudioDraft, val previous: StudioPreviewSide?,
    )

    private suspend fun inspect(action: String, params: JsonObject, now: Long): JsonObject {
        val service = debugger()
        val id = requireNotNull(params.text("project_id"))
        val snapshot = vault.transaction(now) {
            val project = state.projects[id]?.takeIf { it.archivedUntil == null }
                ?: reject("PROJECT_NOT_FOUND", "Project not in this workspace")
            val target = host.resolve(project.targetType, project.targetId)
            if (target.type != project.targetType || target.id != project.targetId) reject("TARGET_CONFLICT", "Project binding changed")
            val expected = params.text("expected_revision")
            if (expected != null && expected != project.head.revision) reject("REVISION_CONFLICT", "Private project changed") {
                put("expected_revision", expected); put("current_revision", project.head.revision)
                put("changed_files", project.head.files.strings()); put("next_action", "project_show")
            }
            val previous = params.text("compare_to")?.let { revision ->
                StudioPreviewSide(revision, "before", read(project.revision(revision)))
            }
            Inspection(project, target, read(project.head), previous)
        }
        val revision = snapshot.project.head.revision
        val stamp = fingerprint(scope, id, revision)
        val env = if ((params.text("level") ?: "full") == "full") service.environment(snapshot.target, params) else null
        if (action == "preview") {
            val renderer = preview ?: reject("PREVIEW_HOST_UNAVAILABLE", "Native preview unavailable")
            val scene = StudioScene.from(params)
            val current = StudioPreviewSide(revision, if (snapshot.previous == null) "current" else "after", snapshot.draft)
            val plan = StudioPreviewPlan(scope, id, checkNotNull(env), scene, StudioAnalysis.modes(params),
                listOfNotNull(snapshot.previous, current), params.text("delivery") ?: "model")
            // 等待绘制期间释放工程锁；每次捕获与交付前重新核对当前快照。
            val output = renderer.render(plan) {
                vault.transaction(System.currentTimeMillis()) {
                    val latest = state.projects[id]
                    if (latest == null || latest.archivedUntil != null || latest.head.revision != revision) false
                    else {
                        val target = host.resolve(latest.targetType, latest.targetId)
                        target.type == latest.targetType && target.id == latest.targetId &&
                            service.environment(target, params).id == plan.env.id
                    }
                }
            }
            return JsonObject(output + ("revision" to JsonPrimitive(revision)))
        }
        val report = service.analysis.check(snapshot.draft, params, env, stamp)
        val data = if (action == "validate") report.body else {
            report.requireValid()
            StudioResolution.describe(snapshot.draft.bundle.manifest.appearance,
                report.results.getValue(requireNotNull(params.text("mode"))), params, checkNotNull(env), stamp)
        }
        return JsonObject(data + ("revision" to JsonPrimitive(revision)))
    }

    suspend fun execute(action: String, params: JsonObject, now: Long = System.currentTimeMillis()): JsonObject =
        if (action in setOf("validate", "resolve", "preview")) inspect(action, params, now) else transact(action, params, now)

    private suspend fun transact(action: String, params: JsonObject, now: Long): JsonObject = vault.transaction(now) {
        val project = params.text("project_id")?.let { key ->
            state.projects[key]?.takeIf { it.archivedUntil == null || it.archivedUntil > now }
                ?: reject("PROJECT_NOT_FOUND", "Project not in this workspace")
        }
        val bound = project?.let {
            val resolved = host.resolve(it.targetType, it.targetId)
            if (resolved.type != it.targetType || resolved.id != it.targetId) reject("TARGET_CONFLICT", "Project binding changed")
            resolved
        }
        val target = if (bound == null || (action == "project_clone" && "target_type" in params)) {
            host.resolve(params.text("target_type") ?: "current", params.text("target_id"))
        } else bound
        val request = params.text("request_id")
        val digest = if (request == null) null else fingerprint(action, target.type, target.id, signature(params).toString())
        if (request != null) {
            val pending = state.intents[request]
            if (pending != null) {
                if (pending.signature != digest) reject("REQUEST_ID_REUSED", "Request content or target changed")
                if (pending.after == target.targetRevision && pending.planned != null) {
                    state = state.copy(intents = state.intents - request,
                        receipts = state.receipts + (request to StudioReceipt(pending.signature, now, pending.planned)))
                    return@transaction pending.planned
                }
                reject("COMMIT_UNKNOWN", "Read the external target before taking further action") {
                    put("target_revision", target.targetRevision); put("studio_revision", target.studioRevision)
                }
            }
            val receipt = state.receipts[request]
            if (receipt != null && now - receipt.timestamp < StudioVault.RECEIPT_TTL) {
                if (receipt.signature != digest) reject("REQUEST_ID_REUSED", "Request content or target changed")
                return@transaction receipt.body
            }
        }
        val expected = params.text("expected_revision")
        if (project != null && expected != null && expected != project.head.revision) {
            reject("REVISION_CONFLICT", "Private project changed") {
                put("expected_revision", expected); put("current_revision", project.head.revision)
                put("changed_files", project.head.files.strings()); put("next_action", "project_show")
            }
        }
        if (project?.archivedUntil != null && action !in setOf("project_show", "history_list", "history_restore")) {
            reject("PROJECT_NOT_FOUND", "Archived project; restore first")
        }
        fun commit(next: StudioProject, data: JsonObject): JsonObject {
            val receipt = StudioReceipt(checkNotNull(digest), now, data)
            state = state.copy(projects = state.projects + (next.id to next), receipts = state.receipts + (checkNotNull(request) to receipt))
            return data
        }
        if (action == "project_list") {
            val rows = state.projects.values.filter { it.targetType == target.type && it.targetId == target.id &&
                (it.archivedUntil == null || params.flag("include_archived") && it.archivedUntil > now)
            }.sortedByDescending { it.nodes.last().timestamp }.map { row ->
                buildJsonObject {
                    put("project_id", row.id); put("name", row.name); put("revision", row.head.revision)
                    put("updated_at", row.nodes.last().timestamp); put("archived", row.archivedUntil != null)
                    row.saved?.let { put("saved_revision", it) }; put("source_state", sourceState(row.head))
                }
            }
            return@transaction buildJsonObject {
                put("studio_revision", target.studioRevision); put("applied_available", target.appliedAvailable)
                page(rows, params, "$scope:${target.type}:${target.id}").renameItems("projects").forEach { (k,v) -> put(k,v) }
            }
        }
        if (action in setOf("project_open", "project_clone", "project_import")) {
            val importing = action == "project_import"
            val draft = when {
                importing -> outputs().importProject(params.getValue("from").jsonObject)
                project == null -> host.open(target, params)
                else -> read(params.text("revision")?.let(project::revision) ?: project.head)
            }
            val root = StudioNode(id(), null, store(draft), now, "edit")
            val next = StudioProject(id(), target.type, target.id, params.text("name") ?: draft.bundle.manifest.studio.name,
                if (importing) "import" else params.text("from") ?: "clone", target.targetRevision, listOf(root))
            val report = summary(next, draft, target)
            if (!importing) return@transaction commit(next, report)
            return@transaction commit(next, JsonObject(report + buildJsonObject {
                put("imported_files", (listOf("manifest.json", draft.bundle.manifest.entry) + draft.bundle.assets.keys).strings())
                put("ignored_sections", listOf("preferences", "layout", "avatars").strings())
            }))
        }
        val current = project ?: reject("PROJECT_NOT_FOUND", "Project required")
        val head = current.head
        val basis = mapOf("revision" to JsonPrimitive(head.revision))
        when (action) {
            "project_show" -> {
                val draft = read(head)
                val include = params["include"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }
                val result = summary(current, draft, target).toMutableMap()
                if ("files" in include) result["files"] = StudioSources.list(draft).getValue("files")
                if ("history" in include) result["history"] = history(current, JsonObject(emptyMap()))
                if ("assets" in include) result["assets"] = draft.bundle.manifest.assets.keys.strings()
                if ("bindings" in include) result["bindings"] = JsonObject(target.target() + buildJsonObject {
                    target.editors.sessionRevision?.let { put("session_revision", it) }
                    put("session_dirty", target.editors.dirty); put("script_dirty", target.editors.scriptDirty)
                    put("studio_dirty", target.editors.studioDirty); put("busy", target.editors.busy)
                    put("target_revision", target.targetRevision); put("studio_revision", target.studioRevision)
                })
                if ("issues" in include) result["issues"] = StudioSources.pending(draft).strings()
                JsonObject(result)
            }
            "project_delete" -> {
                val next = current.copy(archivedUntil = now + ARCHIVE_MS)
                commit(next, buildJsonObject {
                    put("revision", head.revision); put("archived", true); put("recover_until", now + ARCHIVE_MS)
                })
            }
            "project_save" -> {
                val destination = params.text("destination") ?: "private"
                val draft = read(head)
                val checkpoint = id()
                val point = head.copy(kind = "save", timestamp = now, label = params.text("label"), files = emptyList(),
                    assets = emptyList(), checkpointId = checkpoint)
                val next = current.add(point).copy(saved = head.revision)
                fun saved(binding: StudioBinding) = buildJsonObject {
                    summary(next, draft, binding).forEach { (k,v) -> put(k, v) }
                    put("checkpoint_id", checkpoint); put("destination", destination); put("saved", true)
                    put("verified", true); put("applied", false)
                }
                if (destination == "private") commit(next, saved(target)) else {
                    val version = requireNotNull(params.text("expected_studio_revision"))
                    if (version != target.studioRevision) reject("STUDIO_CONFLICT", "Draft changed") {
                        put("studio_revision", target.studioRevision)
                    }
                    if (target.editors.studioDirty) reject("EDITOR_DIRTY", "Studio has unsaved edits")
                    val output = outputs()
                    output.authorize(action, JsonObject(params + ("target" to target.target())))
                    external(checkNotNull(request), checkNotNull(digest), now, next) {
                        saved(target.copy(studioRevision = output.saveStudio(target, draft, version)))
                    }
                }
            }
            in deliveries -> StudioDelivery(outputs(), debugger(), scope).run(this, action, params, current, target, checkNotNull(digest), now)
            in StudioAssets.reads -> {
                val port = assetPort ?: reject("UNSUPPORTED_CAPABILITY", "Asset host unavailable")
                val draft = read(head)
                val data = StudioAssets.query(action, current.id, head.revision, params, draft, scope, port)
                if (action == "asset_info" && "references" in data && debug != null) {
                    val env = debug.environment(target, params)
                    val report = debug.analysis.check(draft, JsonObject(emptyMap()), env, fingerprint(scope, current.id, head.revision))
                    val refs = StudioAssets.references(draft, requireNotNull(params.text("asset_id")), report.results)
                    JsonObject(basis + data + refs + mapOf("diagnostics" to report.body.getValue("diagnostics"),
                        "checked_modes" to report.body.getValue("checked_modes")))
                } else JsonObject(basis + data)
            }
            in StudioAssets.writes, "batch_edit" -> {
                val port = assetPort ?: reject("UNSUPPORTED_CAPABILITY", "Asset host unavailable")
                val edit = StudioBatch.run(read(head), action, params, port, host::source, allowUnknown = delivery != null && debug != null && (action != "batch_edit" || params.text("check") == "full"))
                if (params.flag("dry_run")) return@transaction JsonObject(basis + edit.output)
                val risk = edit.output["dynamic_risks"]
                if (risk != null || action == "batch_edit" && (debug != null || params.text("check") == "full")) {
                    val service = debugger()
                    val level = if (risk != null) "full" else params.text("check") ?: "static"
                    val environment = if (level == "full") service.environment(target, params) else null
                    try {
                        service.analysis.check(edit.draft, params, environment, checkNotNull(digest), level).requireValid()
                    } catch (e: StudioFailure) {
                        if (action != "batch_edit") throw e
                        val steps = params.getValue("steps").jsonArray
                        val file = e.details["diagnostics"]?.jsonArray?.firstOrNull()?.jsonObject?.text("file")
                        val index = steps.indexOfLast { file != null && it.jsonObject.getValue("params").jsonObject.text("file") == file }
                        throw e.at("step_index", if (index >= 0) index else steps.lastIndex)
                    }
                }
                if (risk != null) outputs().authorize("asset_delete", buildJsonObject {
                    put("project_id", current.id); put("revision", head.revision); put("target", target.target()); put("dynamic_risks", risk)
                })
                val files = edit.output.getValue("changed_files").jsonArray.map { it.jsonPrimitive.content }
                val assets = edit.output.getValue("changed_assets").jsonArray.map { it.jsonPrimitive.content }
                val next = if (!edit.output.flag("changed")) current else current.add(
                    StudioNode(id(), head.revision, store(edit.draft), now, "edit", files, assets))
                commit(next, JsonObject(summary(next, edit.draft, target) + edit.output))
            }
            "source_list" -> JsonObject(basis + StudioSources.list(read(head)))
            "source_read" -> JsonObject(basis + StudioSources.read(read(head), params, "$scope:${current.id}:${head.revision}"))
            "source_write", "source_patch" -> {
                val edited = StudioSources.edit(read(head), params, host::source)
                val files = edited.output.getValue("changed_files").jsonArray.map { it.jsonPrimitive.content }
                val next = if (files.isEmpty()) current else current.add(StudioNode(id(), head.revision, store(edited.draft), now, "edit", files))
                commit(next, JsonObject(summary(next, edited.draft, target) + edited.output))
            }
            "history_list" -> JsonObject(basis + history(current, params))
            "history_diff" -> {
                val from = current.revision(requireNotNull(params.text("from_revision")))
                val to = params.text("to_revision")?.let(current::revision) ?: head
                JsonObject(basis + StudioHistoryDiff.compare(describe(from), describe(to), params, "$scope:${current.id}:${head.revision}"))
            }
            "history_restore" -> {
                val old = current.revision(params.getValue("revision").jsonPrimitive.content)
                val draft = read(old)
                val node = StudioNode(id(), head.revision, old.snapshot, now, "restore", listOf("manifest.json", "theme.json", draft.bundle.manifest.entry))
                val next = current.add(node).copy(archivedUntil = null)
                commit(next, JsonObject(summary(next, draft, target) + mapOf("restored_revision" to JsonPrimitive(old.revision), "changed" to JsonPrimitive(true))))
            }
            else -> reject("UNSUPPORTED_CAPABILITY", "Unknown project action")
        }
    }
}

package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.studio.*
import java.util.UUID
import kotlinx.serialization.json.*

internal val StudioBinding.key get() = "$type:$id"
internal data class StudioScriptWrite(
    val after: String,
    val commit: suspend () -> Unit,
    val discard: () -> Unit,
)
internal interface StudioDeliveryPort {
    fun importProject(input: JsonObject): ThemeStudioDraft
    suspend fun saveStudio(target: StudioBinding, draft: ThemeStudioDraft, expected: String): String
    suspend fun stage(target: StudioBinding, bundle: ThemeScriptBundle, session: String): String
    fun previous(): ThemeScriptBundle?
    suspend fun active(target: StudioBinding): Boolean
    suspend fun prepare(target: StudioBinding, next: ThemeScriptBundle?): StudioScriptWrite
    suspend fun export(target: StudioBinding, args: JsonObject, bundle: ThemeScriptBundle, dry: Boolean): JsonObject
    fun authorize(action: String, details: JsonObject)
}

/** 目标版本、提交记录、撤销包与私有历史分离。恢复角色只替换脚本，不回写布局或角色草稿。 */
internal class StudioDelivery(private val port: StudioDeliveryPort, private val debug: StudioDebug, private val scope: String) {
    suspend fun run(tx: StudioVault.Transaction, action: String, params: JsonObject, project: StudioProject,
        target: StudioBinding, digest: String, now: Long): JsonObject = with(tx) {
        val request = requireNotNull(params.text("request_id"))
        val head = project.head
        val dry = params.flag("dry_run")
        val expected = requireNotNull(params.text("expected_target_revision"))
        if (expected != target.targetRevision) reject("TARGET_CONFLICT", "Bound target changed") {
            put("expected_target_revision", expected); put("target_revision", target.targetRevision)
            put("next_action", "project_show")
        }
        val rollback = action == "project_rollback"
        val draft = if (rollback) {
            val item = state.rollbacks[params.text("rollback_id")]
                ?.takeIf { it.project == project.id && it.target == target.key && it.expires > now }
                ?: reject("HISTORY_EXPIRED", "Rollback not available for this project")
            if (item.after != expected) reject("TARGET_CONFLICT", "The applied version was replaced")
            item.snapshot?.let { read(StudioNode("backup", null, it, now, "edit")) }
        } else read(head)
        val env = debug.environment(target, params)
        params.text("preview_id")?.let { StudioPreviewReceipts.verify(it, scope, project.id, head.revision, env.id) }
        if (draft != null) {
            if (StudioSources.pending(draft).isNotEmpty()) reject("SOURCE_PENDING", "Repair unsynchronized sources before delivery")
            debug.analysis.check(draft, JsonObject(emptyMap()), env, digest).requireValid()
        }
        val bundle = draft?.bundle
        val details = buildJsonObject {
            put("target", target.target()); put("project_id", project.id); put("revision", head.revision)
            put("target_revision", expected); put("action", action)
        }
        if (action == "project_export") {
            val data = checkNotNull(bundle)
            val plan = port.export(target, params, data, true)
            if (dry) return@with JsonObject(details + plan)
            port.authorize(action, JsonObject(details + plan + ("destination" to params.getValue("destination"))))
            return@with external(request, digest, now, project) {
                JsonObject(details + port.export(target, params, data, false))
            }
        }
        if (target.editors.studioDirty || target.editors.scriptDirty || target.editors.busy) {
            reject("EDITOR_DIRTY", "A manual script or save is pending")
        }
        if (action == "project_stage") {
            val session = requireNotNull(params.text("expected_session_revision"))
            if (target.editors.sessionRevision == null) reject("SESSION_UNAVAILABLE", "No matching editor")
            if (target.editors.sessionRevision != session) reject("SESSION_CONFLICT", "Editor changed") {
                put("session_revision", target.editors.sessionRevision)
            }
            port.authorize(action, details)
            return@with external(request, digest, now, project) {
                val revision = port.stage(target, checkNotNull(bundle), session)
                JsonObject(details + buildJsonObject {
                    put("session_revision", revision); put("staged", true); put("applied", false)
                })
            }
        }
        val prior = port.previous()
        val same = if (prior == null) bundle == null else bundle != null && prior.sameContent(bundle)
        val active = port.active(target)
        fun reply(revision: String, backup: String?, verified: Boolean) = JsonObject(details + buildJsonObject {
            put("previous_revision", expected); put("target_revision", revision); put("active", active)
            put("changed", !dry && !same); put("verified", verified); put("dry_run", dry)
            put("changed_fields", (if (same) emptyList() else listOf("custom_theme_script_uri")).strings())
            put(if (rollback) "restored" else "applied", !dry)
            if (backup != null) put("rollback_id", backup)
        })
        if (dry) return@with reply(expected, null, false)
        if (same) {
            val data = reply(expected, null, true)
            state = state.copy(receipts = state.receipts + (request to StudioReceipt(digest, now, data)))
            return@with data
        }
        port.authorize(action, details)
        val old = prior?.let { store(ThemeStudioDraft(it)) }
        val write = port.prepare(target, bundle)
        val key = UUID.randomUUID().toString()
        val backup = StudioRollback(project.id, target.key, write.after, old, now + 7L * 24 * 60 * 60 * 1000)
        val planned = reply(write.after, key, true)
        var started = false
        try {
            external(request, digest, now, project, write.after, planned, key to backup) {
                started = true
                write.commit()
                planned
            }
        } catch (e: Exception) {
            if (!started || e is StudioFailure && e.code != "COMMIT_UNKNOWN") write.discard()
            throw e
        }
    }
}

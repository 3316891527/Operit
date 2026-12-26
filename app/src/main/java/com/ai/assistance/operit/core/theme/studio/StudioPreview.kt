package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.ThemeScriptContract
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceDiagnostic
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import java.util.UUID
import kotlinx.serialization.json.*
import kotlin.math.roundToInt

internal fun StudioFrameInput.renderFailure(diagnostic: ThemeSourceDiagnostic?): StudioFailure =
    StudioFailure("RESULT_INVALID", "Native theme evaluation failed", buildJsonObject {
        put("revision", revision); put("valid", false)
        putJsonArray("diagnostics") { addJsonObject {
            put("severity", "error"); put("stage", "render"); put("code", "RESULT_INVALID")
            put("file", bundle.manifest.entry); put("mode", mode)
            put("message", diagnostic?.reason?.take(512) ?: "Native theme evaluation failed")
            diagnostic?.line?.let { put("line", it) }; diagnostic?.column?.let { put("column", it) }
            diagnostic?.path?.let { put("path", it.strings()) }
        } }
    })

internal data class StudioArea(val x: Int, val y: Int, val width: Int, val height: Int) {
    fun scale(w: Int, h: Int, outWidth: Int, outHeight: Int): StudioArea {
        fun dx(n: Int) = (n.toDouble() * outWidth / w).roundToInt()
        fun dy(n: Int) = (n.toDouble() * outHeight / h).roundToInt()
        val left = dx(x).coerceIn(0, outWidth - 1)
        val top = dy(y).coerceIn(0, outHeight - 1)
        return StudioArea(left, top, dx(x + width).coerceIn(left + 1, outWidth) - left,
            dy(y + height).coerceIn(top + 1, outHeight) - top)
    }
    fun json() = buildJsonArray { add(x); add(y); add(width); add(height) }
}

internal data class StudioScene(
    val scene: String, val page: String?, val focus: String?, val state: String?, val popup: String?,
    val crop: Boolean, val time: Int, val edge: Int,
) {
    companion object {
        val chatTargets = setOf("userMessage", "assistantMessage", "composer", "statusBar")
        val targets = mapOf(
            "chat" to chatTargets, "pages" to chatTargets,
            "components" to setOf("settingsCard", "listItem", "toolCard", "button", "statusBar"),
            "navigation" to setOf("navigation", "statusBar"),
        )
        val states = mapOf("button" to setOf("disabled"), "composer" to setOf("processing", "filled"),
            "assistantMessage" to setOf("expanded"))
        val pages = setOf("page.aiChat")
        fun describe(id: String) = buildJsonObject {
            put("id", id); put("kind", "scene"); put("focus", targets.getValue(id).strings())
            putJsonObject("states") { states.filterKeys { it in targets.getValue(id) }.forEach { (key, list) -> put(key, list.strings()) } }
            if (id == "pages") put("page_ids", pages.strings())
            if (id == "chat" || id == "pages") put("popups", ThemeScriptContract.popupSurfaceIds.strings())
            put("crop", listOf("scene", "focus").strings()); put("compare", true); put("gif_time_ms", true)
        }
        fun from(params: JsonObject): StudioScene {
            val scene = requireNotNull(params.text("scene"))
            val page = params.text("page_id")
            val focus = params.text("focus")
            val state = params.text("state")
            val popup = params.text("popup")
            val edge = params.number("max_edge_px") ?: 1440
            val crop = params.text("crop") == "focus"
            if (edge !in 1..1440) reject("RESOURCE_LIMIT", "Maximum image edge is 1440 px")
            if (scene !in targets || scene == "pages" && page !in pages || scene != "pages" && page != null) {
                reject("SCENE_UNAVAILABLE", "No isolated page for this request")
            }
            if (focus != null && focus !in targets.getValue(scene)) reject("SCENE_UNAVAILABLE", "Focus not available in this scene")
            if (focus == null && crop) reject("INVALID_ARGUMENT", "Focus required for crop")
            if (state != null && (focus == null || state !in states[focus].orEmpty())) reject("SCENE_UNAVAILABLE", "State not available for this focus")
            if (popup != null && (scene !in setOf("chat", "pages") || popup !in ThemeScriptContract.popupSurfaceIds)) {
                reject("SCENE_UNAVAILABLE", "Popup not available in this scene")
            }
            return StudioScene(scene, page, focus, state, popup, crop, params.number("time_ms") ?: 0, edge)
        }
    }
}

internal data class StudioPreviewSide(val revision: String, val side: String, val draft: ThemeStudioDraft)
internal data class StudioPreviewPlan(
    val owner: String, val project: String, val env: StudioRenderEnvironment, val scene: StudioScene,
    val modes: List<String>, val sides: List<StudioPreviewSide>, val delivery: String,
) {
    val revision get() = sides.last().revision
    fun frames(): List<Pair<String, StudioFrameInput>> {
        for (side in sides) if (StudioSources.pending(side.draft).isNotEmpty()) {
            reject("SOURCE_PENDING", "Repair pending sources before preview") {
                put("revision", side.revision); put("pending_files", StudioSources.pending(side.draft).strings())
            }
        }
        return modes.flatMap { mode -> sides.map { side ->
            side.side to StudioFrameInput(side.revision, env.targetRevision, env.id, side.draft.bundle,
                env.values, env.viewport, mode, env.inputStyle, scene.scene, scene)
        } }
    }
}

/** 只在原生画面交付成功后记录版本和环境，不持有位图、脚本或聊天正文。 */
internal object StudioPreviewReceipts {
    private val issued = linkedMapOf<String, String>()
    @Synchronized fun remember(plan: StudioPreviewPlan): String {
        val id = UUID.randomUUID().toString()
        issued[id] = fingerprint(plan.owner, plan.project, plan.revision, plan.env.id)
        if (issued.size > 128) issued.remove(issued.keys.first())
        return id
    }
    @Synchronized fun verify(id: String, owner: String, project: String, revision: String, environment: String) {
        if (issued[id] != fingerprint(owner, project, revision, environment)) reject("PREVIEW_STALE", "Generate a new preview")
    }
}

internal fun interface StudioPreviewPort {
    suspend fun render(plan: StudioPreviewPlan, stillCurrent: suspend () -> Boolean): JsonObject
}

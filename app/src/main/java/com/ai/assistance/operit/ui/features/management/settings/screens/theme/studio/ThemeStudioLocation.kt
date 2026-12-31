package com.ai.assistance.operit.ui.features.management.settings.screens.theme.studio

import android.content.Context

/** 编辑位置属于本机工程，不随主题导出，也不参与主题草稿的保存或放弃。 */
internal data class StudioLocation(
    val mode: String,
    val targetId: String,
    val workspace: StudioWorkspace,
    val scene: StudioScene,
    val property: StudioProperty,
    val previewState: String,
    val inputStyle: String,
    val previewCollapsed: Boolean,
    val textTarget: String = "global",
)

internal class ThemeStudioLocationStore(context: Context, projectId: String) {
    private val preferences = context.applicationContext.getSharedPreferences("theme_studio_location", Context.MODE_PRIVATE)
    private val prefix = "$projectId."

    // 位置不是主题内容。只恢复当前目录仍然支持的选项，不把已删除的定位写回工程。
    fun read(initial: StudioLocation): StudioLocation {
        val targetId = preferences.getString(prefix + "target", null)
        val target = ThemeStudioTargets.firstOrNull { it.id == targetId }
        val workspace = preferences.getString(prefix + "workspace", null)
        val property = preferences.getString(prefix + "property", null)
        val state = preferences.getString(prefix + "state", null)
        val text = preferences.getString(prefix + "text_target", null)
        return initial.copy(
            mode = preferences.getString(prefix + "mode", null)?.takeIf { it == "light" || it == "dark" } ?: initial.mode,
            targetId = target?.id ?: initial.targetId,
            workspace = StudioWorkspace.entries.firstOrNull { it.name == workspace } ?: initial.workspace,
            scene = target?.scene ?: initial.scene,
            property = target?.properties?.firstOrNull { it.name == property } ?: initial.property,
            previewState = state?.takeIf { target != null && it in target.states } ?: initial.previewState,
            inputStyle = preferences.getString(prefix + "input_style", null)?.takeIf { it == "classic" || it == "agent" }
                ?: initial.inputStyle,
            previewCollapsed = preferences.getBoolean(prefix + "preview_collapsed", initial.previewCollapsed),
            textTarget = text?.takeIf { it in com.ai.assistance.operit.data.theme.script.ThemeStyleTargets.textIds }
                ?: initial.textTarget,
        )
    }

    fun write(location: StudioLocation) {
        // 一次事务保存整组位置，避免模式与编辑对象来自不同次切换。
        preferences.edit()
            .putString(prefix + "mode", location.mode)
            .putString(prefix + "target", location.targetId)
            .putString(prefix + "workspace", location.workspace.name)
            .putString(prefix + "scene", location.scene.name)
            .putString(prefix + "property", location.property.name)
            .putString(prefix + "state", location.previewState)
            .putString(prefix + "input_style", location.inputStyle)
            .putBoolean(prefix + "preview_collapsed", location.previewCollapsed)
            .putString(prefix + "text_target", location.textTarget)
            .apply()
    }
}

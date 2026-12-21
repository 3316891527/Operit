package com.ai.assistance.operit.ui.features.extensions.packages.screens

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.commands.PlatformCommandExecutor
import com.ai.assistance.operit.core.tools.protocol.ToolResult
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.core.tools.skill.SkillManager
import com.ai.assistance.operit.util.AssetCopyUtils
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private val activeSetup = MutableStateFlow<AuthoringSkill?>(null)
internal val authoringSkillSetup = activeSetup.asStateFlow()

internal fun runQuickPluginCreatorSetup(context: Context, toolHandler: AIToolHandler): ToolResult =
    runAuthoringSkillSetup(context, AuthoringSkill.PLUGIN) { toolHandler }

internal fun runAuthoringSkillSetup(
    context: Context,
    skill: AuthoringSkill,
    toolHandler: () -> AIToolHandler = { AIToolHandler.getInstance(context) },
): ToolResult {
    val failure = context.getString(skill.failureMessage)
    fun failed(message: String) = ToolResult(
        toolName = PlatformCommandExecutor.TOOL_NAME, success = false,
        result = StringResultData(""), error = message,
    )
    // 快速创作与市场共用入口。安装器始终来自应用私有缓存中的 APK 副本，不执行下载目录里的脚本。
    if (!activeSetup.compareAndSet(null, skill)) return failed(context.getString(R.string.extension_updating))
    return try {
        val existing = SkillManager.getInstance(context).installedNameInDirectory(skill.id)
        if (existing != null && existing != skill.id) {
            return failed(context.getString(R.string.skill_error_import_duplicate_name, skill.id))
        }
        val scriptFile = AssetCopyUtils.copyAssetToCache(context, skill.installer, overwrite = true)
        quickPluginCreatorSetupResult(
            result = toolHandler().executeTool(quickPluginCreatorSetupTool(scriptFile.absolutePath, skill)),
            successMessage = context.getString(skill.successMessage),
            failureMessage = failure,
            skill = skill,
        )
    } catch (error: Exception) {
        AppLogger.e("AuthoringSkill", "开发技能安装失败：${skill.id}", error)
        failed(error.message ?: failure)
    } finally {
        activeSetup.value = null
    }
}

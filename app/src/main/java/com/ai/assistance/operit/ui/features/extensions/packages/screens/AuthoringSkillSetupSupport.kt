package com.ai.assistance.operit.ui.features.extensions.packages.screens

import android.content.Context
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.commands.PlatformCommandExecutor
import com.ai.assistance.operit.core.tools.protocol.ToolResult
import com.ai.assistance.operit.core.tools.runtime.AIToolHandler
import com.ai.assistance.operit.core.tools.skill.SkillManager
import com.ai.assistance.operit.ui.features.extensions.packages.market.AuthoringSkillUpdates
import com.ai.assistance.operit.util.AssetCopyUtils
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private val activeSetup = MutableStateFlow<AuthoringSkill?>(null)
internal val authoringSkillSetup = activeSetup.asStateFlow()

internal fun runAuthoringSkillSetup(
    context: Context,
    skill: AuthoringSkill,
): ToolResult {
    val failure = context.getString(skill.failureMessage)
    fun failed(message: String) = ToolResult(
        toolName = PlatformCommandExecutor.TOOL_NAME, success = false,
        result = StringResultData(""), error = message,
    )
    // 安装器始终来自应用私有缓存中的 APK 副本，不执行下载目录里的脚本。
    if (!activeSetup.compareAndSet(null, skill)) return failed(context.getString(R.string.extension_updating))
    return try {
        if (AuthoringSkillUpdates.checking.value) return failed(context.getString(R.string.checking_updates))
        val manager = SkillManager.getInstance(context)
        val existing = manager.installedNameInDirectory(skill.id)
        if (existing != null && existing != skill.id) {
            return failed(context.getString(R.string.skill_error_import_duplicate_name, skill.id))
        }
        // 防止列表刷新前的第二次点击将一次安装变成无条件重装。
        if (existing == skill.id && AuthoringSkillUpdates.available.value[skill] != AuthoringSkillUpdates.stamp(manager, skill)) {
            return failed(context.getString(R.string.installed))
        }
        val scriptFile = AssetCopyUtils.copyAssetToCache(context, skill.installer, overwrite = true)
        authoringSkillSetupResult(
            result = AIToolHandler.getInstance(context).executeTool(authoringSkillSetupTool(scriptFile.absolutePath, skill)),
            successMessage = context.getString(skill.successMessage),
            failureMessage = failure,
            skill = skill,
        ).also { if (it.success) AuthoringSkillUpdates.clear(skill) }
    } catch (error: Exception) {
        AppLogger.e("AuthoringSkill", "开发技能安装失败：${skill.id}", error)
        failed(error.message ?: failure)
    } finally {
        activeSetup.value = null
    }
}

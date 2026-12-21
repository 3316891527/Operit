package com.ai.assistance.operit.ui.features.extensions.packages.screens

import com.ai.assistance.operit.core.tools.SandboxScriptExecutionResultData
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.core.tools.commands.PlatformCommandExecutor
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.core.tools.protocol.ToolResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

internal const val AUTHORING_SKILL_INSTALL_WAIT_MS = 600_000L

/** 安装是宿主内部操作，沿用结构化命令，不再依赖包中已移除的枚举工具。 */
internal fun authoringSkillSetupTool(scriptPath: String, skill: AuthoringSkill): AITool {
    val body = buildJsonObject {
        put("source_path", scriptPath)
        put("script_label", "${skill.id} installer")
        put("wait_ms", AUTHORING_SKILL_INSTALL_WAIT_MS)
    }
    val args = buildJsonArray { add("script"); add("run"); add(body.toString()) }
    return AITool(PlatformCommandExecutor.TOOL_NAME, listOf(ToolParameter("args", args.toString())))
}

/** 脚本完成不等于安装完成；失败回执、缺失回执和未校验的资料均不能显示成功。 */
internal fun authoringSkillSetupResult(
    result: ToolResult,
    successMessage: String,
    failureMessage: String,
    skill: AuthoringSkill,
): ToolResult {
    fun failure(message: String) = result.copy(success = false, error = message)
    if (!result.success) return result
    val execution = result.result as? SandboxScriptExecutionResultData
        ?: return failure("$failureMessage: invalid script execution result")
    if (!execution.success) return failure(execution.error ?: failureMessage)
    val receipt = execution.result as? JsonObject
        ?: return failure("$failureMessage: missing installation receipt")
    if ((receipt["success"] as? JsonPrimitive)?.booleanOrNull != true) {
        return failure((receipt["message"] as? JsonPrimitive)?.contentOrNull ?: failureMessage)
    }
    val data = receipt["data"] as? JsonObject
        ?: return failure("$failureMessage: missing installation details")
    val count = (data["documentation_count"] as? JsonPrimitive)?.intOrNull
    val verified = (data["documentation_verified_count"] as? JsonPrimitive)?.intOrNull
    if (count == null || count <= 0 || verified != count ||
        (data["installation_verified"] as? JsonPrimitive)?.booleanOrNull != true ||
        (data["skill_name"] as? JsonPrimitive)?.contentOrNull != skill.id
    ) return failure("$failureMessage: incomplete installation verification")
    if (skill == AuthoringSkill.THEME) {
        val repository = (data["documentation_repository"] as? JsonPrimitive)?.contentOrNull
        val revision = (data["documentation_revision"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        if (repository != skill.repository || !revision.matches(Regex("[0-9a-f]{40}"))) {
            return failure("$failureMessage: invalid theme source")
        }
    }
    return result.copy(success = true, result = StringResultData(successMessage), error = null)
}

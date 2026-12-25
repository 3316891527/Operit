package com.ai.assistance.operit.core.tools.commands.studio

import com.ai.assistance.operit.core.theme.studio.*
import com.ai.assistance.operit.core.tools.StudioResultData
import com.ai.assistance.operit.core.tools.commands.PlatformCommandExecutor
import com.ai.assistance.operit.core.tools.commands.PlatformCommandSpec
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolResult
import kotlinx.serialization.json.*

internal object StudioCommands {
    val available = setOf("inspect") + StudioProjects.actions
    val specs by lazy {
        available.map { action ->
            val definition = StudioProtocol.actions.getValue(action).jsonObject
            PlatformCommandSpec(
                path = "theme_studio $action", target = "@studio:$action",
                description = definition.text("rule").orEmpty().substringBefore('。'),
                jsonBody = true, bodyRequired = definition.text("base") !in setOf("—", "T"), studioAction = action,
            )
        }
    }

    fun execute(tool: AITool, env: StudioEnvironment): ToolResult = execute(tool, env, null)

    fun execute(tool: AITool, env: StudioEnvironment, projects: (() -> StudioProjects)?): ToolResult {
        val action = tool.name.removePrefix(StudioProtocol.PREFIX)
        val header = mutableMapOf<String, JsonElement>(
            "api_version" to JsonPrimitive(StudioProtocol.VERSION), "action" to JsonPrimitive(action),
            "warnings" to JsonArray(emptyList()), "diagnostics" to JsonArray(emptyList()),
        )
        return try {
            if (action !in env.actions) reject("PERMISSION_DENIED", "Action unavailable")
            val inputs = tool.parameters.filterNot { it.name in PlatformCommandExecutor.contextParameterNames }
            val raw = inputs.singleOrNull()?.takeIf { it.name == "params" }?.value
                ?: reject("INVALID_ARGUMENT", "Expected a single params object")
            val params = StudioProtocol.decode(action, raw)
            listOf("project_id", "request_id").forEach { key -> params[key]?.let { header[key] = it } }
            if (action == "batch_edit") {
                if (params.text("check") == "full" && ("validate" !in env.actions ||
                    env.authorizeStep?.invoke("validate", buildJsonObject {
                        put("project_id", params.getValue("project_id")); put("expected_revision", params.getValue("expected_revision"))
                        put("level", "full")
                    }) != true)) reject("PERMISSION_DENIED", "Full validation not authorized")
                params.getValue("steps").jsonArray.forEachIndexed { index, step ->
                    val name = requireNotNull(step.jsonObject.text("action"))
                    val body = step.jsonObject.getValue("params").jsonObject
                    if (name !in env.actions || env.authorizeStep?.invoke(name, body) != true) {
                        reject("PERMISSION_DENIED", "Step not authorized") { put("step_index", index) }
                    }
                }
            }
            val output = when (action) {
                "inspect" -> StudioInspector.inspect(params, env)
                in StudioProjects.actions -> {
                    val factory = projects ?: reject("PERMISSION_DENIED", "Conversation required")
                    try {
                        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { factory().execute(action, params) }
                    } catch (e: StudioFailure) { throw e }
                    catch (e: com.ai.assistance.operit.data.theme.script.ThemeResourceLimitException) { throw StudioSources.limitFailure(e) }
                    catch (e: java.io.IOException) { reject("SAVE_FAILED", "Project storage unavailable") }
                    catch (e: IllegalArgumentException) { reject("SOURCE_INVALID", "Invalid project data") }
                }
                else -> reject("UNSUPPORTED_CAPABILITY", "Action not installed")
            }
            ToolResult(tool.name, true, StudioResultData(JsonObject(header + output)))
        } catch (e: StudioFailure) {
            val error = buildJsonObject {
                put("code", e.code); if (e.code != "COMMIT_UNKNOWN") put("changed", false); put("retryable", false)
                e.details.forEach { (k, v) -> put(k, v) }
            }
            ToolResult(tool.name, false, StudioResultData(JsonObject(header + error)), e.message)
        }
    }
}

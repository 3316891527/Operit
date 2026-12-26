package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.core.tools.StudioResultData
import com.ai.assistance.operit.core.tools.commands.*
import com.ai.assistance.operit.core.tools.commands.studio.StudioCommands
import com.ai.assistance.operit.core.tools.javascript.JsToolResultJson
import com.ai.assistance.operit.core.tools.protocol.*
import com.ai.assistance.operit.data.theme.script.ThemeScriptSettings
import kotlinx.serialization.json.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class StudioCommandsTest {
    private val env = StudioEnvironment("C", "A", setOf("inspect"), false, true, setOf("paper"), {
        ThemeScriptSettings(mapOf("theme_mode" to "private_value"), emptyMap(), emptyMap(), emptyMap())
    })
    private fun run(vararg args: String, allowed: Boolean = true): ToolResult {
        val dispatcher = PlatformCommandDispatcher(listOf(ToolParameter("__operit_package_chat_id", "C")),
            { false }, { allowed }, { StudioCommands.execute(it, env) }, "denied")
        return PlatformCommandExecutor(dispatcher::execute, { emptyList() }, { null }, { allowed }, "/skills")
            .execute(AITool("execute_cli_command", listOf(ToolParameter("args", JSONArray(args.toList()).toString()))))
    }
    @Test fun groupAndActionHelpRespectAccess() {
        assertTrue(run("help", "theme_studio").result.toString().contains("theme_studio inspect"))
        assertTrue(run("--json", "help", "theme_studio", "inspect").result.toString().contains("example"))
        assertFalse(run("help", "theme_studio", allowed = false).success)
        assertFalse(run("theme_studio", "inspect", allowed = false).success)
    }
    @Test fun onlyReadSettingNames() {
        val output = run("theme_studio", "inspect", """{"topic":"settings"}""")
        assertTrue(output.success); assertTrue(output.result.toString().contains("theme_mode"))
        assertFalse(output.result.toString().contains("private_value"))
    }
    @Test fun structuredFailureAndSdkBody() {
        val output = run("theme_studio", "inspect", """{"confirmed":true}""")
        assertFalse(output.success)
        val body = JsToolResultJson.encodeStructured(output.result).jsonObject
        assertEquals("UNKNOWN_FIELD", body.text("code")); assertEquals("inspect", body.text("action"))
        assertFalse(body.flag("changed")); assertFalse(body.containsKey("__type"))
    }
    @Test fun discoverActualDescriptorAndBindCursor() {
        val out = run("theme_studio", "inspect", """{"topic":"fields","path":["surfaces","assistantMessage","shape"]}""")
        assertTrue(out.success); assertTrue(out.result.toString().contains("radius"))
        val request = buildJsonObject { put("topic", "targets"); put("limit", 1) }
        val first = StudioInspector.inspect(request, env)
        val next = JsonObject(request + ("cursor" to first.getValue("next_cursor")))
        assertNotEquals(first["items"], StudioInspector.inspect(next, env)["items"])
        assertThrows(StudioFailure::class.java) { StudioInspector.inspect(next, env.copy(chatId = "other")) }
    }
    @Test fun oneObjectOnlyAndNoFlattening() {
        assertFalse(run("theme_studio", "inspect", "{}", "{}").success)
        val parsed = PlatformCommandRegistry.parse(listOf("theme_studio", "inspect", "{\"limit\":\"2\"}")) as PlatformCommandRequest.Invoke
        assertEquals("{\"limit\":\"2\"}", parsed.parameters["params"])
        val error = run("theme_studio", "inspect", parsed.parameters.getValue("params"))
        assertFalse(error.success); assertEquals("INVALID_ARGUMENT", (error.result as StudioResultData).body.text("code"))
    }
}

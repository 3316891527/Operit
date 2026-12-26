package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.core.tools.commands.*
import com.ai.assistance.operit.core.tools.commands.studio.StudioCommands
import com.ai.assistance.operit.core.tools.protocol.*
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.studio.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StudioProjectsTest {
    @get:Rule val dir = TemporaryFolder()
    private var active = "A"
    private var allowed = true
    private val host = object : StudioProjectHost {
        override suspend fun resolve(type: String, id: String?): StudioBinding {
            if (!allowed) reject("PERMISSION_DENIED", "Role unavailable")
            return StudioBinding(if (type == "current") "card" else type, id ?: active, "T0", "absent", false)
        }
        override fun open(target: StudioBinding, params: JsonObject): ThemeStudioDraft {
            if (params.text("from") != "blank") reject("NO_STUDIO_PROJECT", "Draft absent")
            return ThemeStudioDraft(ThemeScriptBundle(ThemeScriptManifest(1, "assets/code.js"), ThemeScriptDefaults.SOURCE, emptyMap()))
        }
        override fun source(input: JsonObject): String = reject("SOURCE_UNAVAILABLE", "No attachments")
    }
    private fun service(owner: String = "actor") = StudioProjects(StudioVault(dir.root, fingerprint(owner)), host, owner)
    private val open = buildJsonObject { put("from", "blank"); put("request_id", "create") }
    private fun id(project: JsonObject) = buildJsonObject { put("project_id", project.getValue("project_id")) }
    private fun write(project: JsonObject, request: String, extras: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
        put("project_id", project.getValue("project_id")); put("expected_revision", project.getValue("revision"))
        put("request_id", request); extras()
    }
    private fun source(project: JsonObject, request: String) = write(project, request) {
        put("file", "theme.json"); put("text", """{"apiVersion":1,"surfaces":{"button":{"fillColor":"#123456"}}}""")
    }
    private suspend fun code(block: suspend () -> Any): String {
        try { block() } catch (e: StudioFailure) { return e.code }
        error("Operation should not succeed")
    }

    @Test fun realDispatcherEditsAndReopens() {
        val env = StudioEnvironment("chat", "role", StudioCommands.available, false, false, emptySet(), { error("unexpected") })
        val dispatcher = PlatformCommandDispatcher(emptyList(), { false }, { true }, { tool ->
            StudioCommands.execute(tool, env) { service() }
        }, "denied")
        val cli = PlatformCommandExecutor(dispatcher::execute, { emptyList() }, { null }, { true }, "/skills")
        fun run(action: String, args: JsonObject): JsonObject {
            val raw = JSONArray(listOf("theme_studio", action, args.toString())).toString()
            val result = cli.execute(AITool("execute_cli_command", listOf(ToolParameter("args", raw))))
            assertTrue(result.error, result.success)
            return Json.parseToJsonElement(result.result.toString()).jsonObject
        }
        val initial = run("project_open", open)
        val changed = run("source_patch", write(initial, "edit") {
            put("file", "theme.json")
            put("edits", Json.parseToJsonElement("""[{"op":"set","path":["surfaces","assistantMessage","shape","radius"],"value":24}]"""))
        })
        val saved = run("project_save", write(changed, "save"))
        assertTrue(saved.flag("saved")); assertFalse(saved.flag("applied")); assertFalse(saved.flag("dirty"))
        val read = run("source_read", buildJsonObject {
            put("project_id", saved.getValue("project_id")); put("file", "manifest.json"); put("view", "value")
            put("path", listOf("appearance", "surfaces", "assistantMessage", "shape", "radius").strings())
        })
        assertEquals(24f, read.getValue("value").jsonPrimitive.float)
        assertEquals(changed["revision"], read["revision"])
    }

    @Test fun retrySurvivesReopeningAndChecksAccessFirst() = runBlocking {
        val first = service().execute("project_open", open)
        assertEquals(first, service().execute("project_open", open))
        val args = source(first, "edit")
        val second = service().execute("source_write", args)
        assertEquals(second, service().execute("source_write", args))
        assertEquals("REVISION_CONFLICT", code { service().execute("source_write", source(first, "another")) })
        assertEquals("REQUEST_ID_REUSED", code { service().execute("source_write", source(second, "edit")) })
        val same = service().execute("source_write", source(second, "identical"))
        assertFalse(same.flag("changed")); assertEquals(second["revision"], same["revision"])
        allowed = false
        assertEquals("PERMISSION_DENIED", code { service().execute("source_write", args) })
    }

    @Test fun concurrentWritersDoNotOverwrite() = runBlocking {
        val initial = service().execute("project_open", open)
        val jobs = listOf("one", "two").map { request -> async(Dispatchers.Default) {
            try { service().execute("source_write", source(initial, request)); "accepted" } catch (e: StudioFailure) { e.code }
        } }
        assertEquals(setOf("accepted", "REVISION_CONFLICT"), jobs.awaitAll().toSet())
        assertEquals(2, service().execute("history_list", id(initial)).getValue("entries").jsonArray.size)
    }

    @Test fun ownWorkspaceAndFixedTarget() = runBlocking {
        val project = service().execute("project_open", open)
        active = "B"
        val show = service().execute("project_show", id(project))
        assertEquals("A", show.getValue("target").jsonObject.text("target_id"))
        assertEquals("PROJECT_NOT_FOUND", code { service("another").execute("project_show", id(project)) })
        assertTrue(service().execute("project_list", JsonObject(emptyMap())).getValue("projects").jsonArray.isEmpty())
        val copied = service().execute("project_clone", buildJsonObject {
            put("project_id", project.getValue("project_id")); put("name", "new"); put("target_type", "current"); put("request_id", "clone")
        })
        assertEquals("B", copied.getValue("target").jsonObject.text("target_id"))
        assertNotEquals(project["project_id"], copied["project_id"])
    }

    @Test fun archiveAndRestoreCreateNewHeadWithoutApplying() = runBlocking {
        val original = service().execute("project_open", open)
        val edited = service().execute("source_write", source(original, "first"))
        service().execute("project_delete", write(edited, "archive"))
        assertEquals("PROJECT_NOT_FOUND", code { service().execute("source_write", source(edited, "again")) })
        val restored = service().execute("history_restore", write(edited, "recover") { put("revision", original.getValue("revision")) })
        assertFalse(restored.flag("archived")); assertNotEquals(original["revision"], restored["revision"])
        assertEquals(3, service().execute("history_list", id(original)).getValue("entries").jsonArray.size)
    }

    @Test fun distinctSavePointsProtectVersionsAndReplayDoesNotCreateAnother() = runBlocking {
        val initial = service().execute("project_open", open)
        val args = write(initial, "first")
        val first = service().execute("project_save", args)
        assertEquals(first, service().execute("project_save", args))
        val other = service().execute("project_save", write(initial, "second"))
        assertNotEquals(first["checkpoint_id"], other["checkpoint_id"])
        assertEquals(first["revision"], other["revision"])
        assertEquals(3, service().execute("history_list", id(initial)).getValue("entries").jsonArray.size)
    }

    @Test fun missingStudioDraftNeverOpensBlank() = runBlocking {
        val args = JsonObject(open + ("from" to JsonPrimitive("studio")))
        assertEquals("NO_STUDIO_PROJECT", code { service().execute("project_open", args) })
        assertTrue(service().execute("project_list", JsonObject(emptyMap())).getValue("projects").jsonArray.isEmpty())
    }

    @Test fun sourceFailureDoesNotPublishReceiptOrContent() = runBlocking {
        val initial = service().execute("project_open", open)
        val invalid = write(initial, "edit") { put("file", "theme.json"); put("text", "{") }
        assertEquals("SOURCE_INVALID", code { service().execute("source_write", invalid) })
        assertEquals(initial["revision"], service().execute("project_show", id(initial))["revision"])
        assertTrue(service().execute("source_write", source(initial, "edit")).flag("changed"))
    }
}

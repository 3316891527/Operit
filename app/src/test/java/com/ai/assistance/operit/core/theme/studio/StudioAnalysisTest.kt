package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceDiagnostic
import com.ai.assistance.operit.data.theme.studio.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StudioAnalysisTest {
    @get:Rule val temp = TemporaryFolder()
    private val binding = StudioBinding("card", "A", "T", "absent", false)
    private val preferences = ThemePreferenceValues(strings = mapOf("input_style" to "classic"))
    private val viewport = ThemeScriptViewport(360f, 720f, 2f, 1f)
    private val env = StudioRenderEnvironment("T", preferences, viewport, "classic")
    private val empty = JsonObject(emptyMap())
    private val draft = ThemeStudioDraft(ThemeScriptBundle(ThemeScriptManifest(1, "assets/app.js"), ThemeScriptDefaults.SOURCE, emptyMap()))
    private val modes = mutableListOf<String>()
    private var fail: String? = null
    private var compiled = 0
    private var prepared = 0
    private val runtime = object : StudioScriptRuntime {
        override fun compile(source: String, file: String) {
            compiled++
            if (source == "!") throw ThemeScriptFailure(ThemeSourceDiagnostic(file, "syntax", line = 1, column = 1))
        }
        override fun prepare(bundle: ThemeScriptBundle): (ThemeScriptAppearance) -> Unit { prepared++; return {} }
        override suspend fun render(bundle: ThemeScriptBundle, environment: StudioRenderEnvironment, mode: String): ThemeScriptAppearance {
            modes.add(mode)
            if (mode == fail) throw ThemeScriptFailure(ThemeSourceDiagnostic(bundle.manifest.entry, "bad", line = 9))
            return bundle.manifest.appearance.forMode(mode)
        }
    }
    private val port = object : StudioAssetPort {
        override fun read(input: JsonObject, path: String, remainingBytes: Long): ByteArray = error("unexpected read")
        override fun describe(path: String, bytes: ByteArray, verify: Boolean): JsonObject = error("unexpected asset")
        override fun display(action: String, project: String, revision: String, params: JsonObject, selected: List<StudioAsset>): JsonObject = error("unexpected image")
    }
    private val host = object : StudioProjectHost {
        override suspend fun resolve(type: String, id: String?) = binding
        override fun open(target: StudioBinding, params: JsonObject) = draft
        override fun source(input: JsonObject) = error("unexpected input")
    }
    private val analysis = StudioAnalysis(runtime, port)
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun check(d: ThemeStudioDraft = draft, params: String = "{}") = runBlocking { analysis.check(d, json(params), env, "R").body }
    private fun service() = StudioProjects(StudioVault(temp.root, fingerprint("actor")), host, "owner", port, StudioDebug(analysis) { _, _ -> env })

    @Test fun syntaxOnlyReadsOneViewAndNeverExecutes() {
        val pending = draft.copy(sources = mapOf("theme.json" to ThemeStudioSourceBuffer("", "{\n!", true)))
        val body = check(pending, """{"level":"syntax","file":"theme.json"}""")
        assertFalse(body.flag("valid")); assertEquals(0, compiled); assertEquals(0, prepared); assertTrue(modes.isEmpty())
        val problem = body.getValue("diagnostics").jsonArray.single().jsonObject
        assertEquals("parse", problem.text("stage")); assertEquals(2, problem.number("line"))
    }
    @Test fun staticCompilesWithoutExecutionAndPendingCannotUsePreviousProgram() {
        assertTrue(check(params = """{"level":"static"}""").flag("valid"))
        assertEquals(1, compiled); assertEquals(1, prepared); assertTrue(modes.isEmpty())
        val pending = draft.copy(sources = mapOf("assets/app.js" to ThemeStudioSourceBuffer("", "!", true)))
        val report = check(pending)
        assertFalse(report.flag("valid")); assertFalse("validation_id" in report); assertTrue(modes.isEmpty())
        assertEquals("JS_COMPILE", report.getValue("diagnostics").jsonArray.single().jsonObject.text("code"))
    }
    @Test fun darkFailureCannotCertifyThePair() {
        fail = "dark"
        val report = check()
        assertFalse(report.flag("valid")); assertEquals(listOf("light", "dark"), modes); assertFalse("validation_id" in report)
        val problem = report.getValue("diagnostics").jsonArray.single().jsonObject
        assertEquals(9, problem.number("line")); assertEquals("dark", problem.text("mode")); assertFalse("column" in problem)
        val light = check(params = """{"modes":["light"]}""")
        assertTrue(light.flag("valid")); assertNotNull(light["validation_id"]); assertEquals(listOf("light").strings(), light["checked_modes"])
    }
    @Test fun viewportComesFromHostOrExplicitInputAndChangesIdentity() {
        val device = StudioRenderEnvironment.select(binding, preferences, empty) { viewport }
        val custom = StudioRenderEnvironment.select(binding, preferences, json("""{"input_style":"agent","viewport":{"width_dp":840,"height_dp":432,"density":2,"font_scale":1.2}}""")) { error("not device") }
        assertEquals("expanded", custom.viewport.widthSizeClass); assertEquals("agent", custom.settings("dark").string("input_style"))
        assertNotEquals(device.id, custom.id); assertEquals(env.id, device.id)
    }
    @Test fun resolutionDistinguishesBaseModeAndScript() {
        val appearance = ThemeScriptContract.decodeResult("""{"apiVersion":1,"surfaces":{"button":{"fillColor":"#123456"}},"modes":{"dark":{"surfaces":{"button":{"fillColor":"#654321"}}}}}""", draft.bundle.manifest)
        val result = appearance.forMode("dark").copy(surfaces = mapOf("button" to ThemeScriptSurface(fillColor = "#FFEEDD")))
        val args = json("""{"mode":"dark","path":["surfaces","button","fillColor"]}""")
        val data = StudioResolution.describe(appearance, result, args, env, "r1")
        assertEquals("#123456", data.text("base")); assertEquals("#654321", data.text("mode_input")); assertEquals("#FFEEDD", data.text("resolved"))
        assertTrue(data.flag("changed_by_script"))
        assertFalse(StudioResolution.describe(appearance, appearance.forMode("dark"), args, env, "r1").flag("changed_by_script"))
    }
    @Test fun resolutionPagesAreBoundToContentAndEnvironment() {
        val base = ThemeScriptAppearance(1, surfaces = (1..85).associate { "item.$it" to ThemeScriptSurface(fillColor = "#123456") })
        val args = json("""{"mode":"light","path":["surfaces"]}""")
        val first = StudioResolution.describe(base, base, args, env, "r1")
        val next = JsonObject(args + ("cursor" to first.getValue("next_cursor")))
        val second = StudioResolution.describe(base, base, next, env, "r1")
        assertTrue(first.getValue("base").jsonObject.keys.intersect(second.getValue("base").jsonObject.keys).isEmpty())
        assertEquals("CURSOR_STALE", assertThrows(StudioFailure::class.java) { StudioResolution.describe(base, base, next, env, "r2") }.code)
    }
    @Test fun fullBatchHasNoSideEffectsWhenOneModeFails() {
        val projects = service()
        fun run(name: String, args: JsonObject) = runBlocking { projects.execute(name, StudioProtocol.decode(name, args.toString())) }
        val project = run("project_open", json("""{"from":"blank","request_id":"open"}"""))
        val id = buildJsonObject { put("project_id", project.getValue("project_id")) }
        val params = JsonObject(id + json("""{"request_id":"B","check":"full","steps":[{"action":"folder_edit","params":{"op":"create","path":"assets/look"}}]}""") + ("expected_revision" to project.getValue("revision")))
        fail = "dark"
        val error = assertThrows(StudioFailure::class.java) { run("batch_edit", params) }
        assertEquals("JS_RUNTIME", error.code); assertEquals(0, error.details.number("step_index"))
        assertEquals(project["revision"], run("project_show", id)["revision"])
        fail = null
        val changed = run("batch_edit", params)
        assertNotEquals(project["revision"], changed["revision"]); assertEquals(changed, run("batch_edit", params))
        assertEquals(4, modes.size); assertTrue(run("validate", id).flag("valid"))
        val result = run("resolve", JsonObject(id + json("""{"mode":"light","path":["apiVersion"]}""")))
        assertEquals(1, result.number("resolved")); assertEquals(changed["revision"], result["revision"])
    }

    @Test fun concurrentEditDuringCaptureIsObservableWithoutBlockingTheWriter() = runBlocking {
        val service = service()
        val info = service.execute("project_open", json("""{"from":"blank","request_id":"open"}"""))
        val id = buildJsonObject { put("project_id", info.getValue("project_id")) }
        val renderer = StudioPreviewPort { plan, current ->
            assertTrue(current()); assertEquals(info.text("revision"), plan.revision)
            service.execute("folder_edit", JsonObject(id + json("""{"op":"create","path":"assets/test","request_id":"n"}""") + ("expected_revision" to info.getValue("revision"))))
            assertFalse(current())
            reject("PREVIEW_STALE", "Changed while drawing")
        }
        val projects = StudioProjects(StudioVault(temp.root, fingerprint("actor")), host, "owner", port,
            StudioDebug(analysis) { _, _ -> env }, renderer)
        val failure = try {
            kotlinx.coroutines.withTimeout(5000) { projects.execute("preview", JsonObject(id + json("""{"scene":"chat"}"""))) }
            error("expected stale")
        } catch (e: StudioFailure) { e }
        assertEquals("PREVIEW_STALE", failure.code)
    }
}

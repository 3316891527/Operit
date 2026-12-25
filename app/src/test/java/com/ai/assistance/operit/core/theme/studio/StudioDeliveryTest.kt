package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.core.tools.commands.studio.StudioCommands
import com.ai.assistance.operit.data.preferences.ThemePreferenceValues
import com.ai.assistance.operit.data.preferences.layout.ChatLayoutSettings
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundleStore
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.script.authoring.ThemeSourceDiagnostic
import com.ai.assistance.operit.data.theme.studio.*
import com.ai.assistance.operit.data.themesharing.ThemeArchive
import com.ai.assistance.operit.data.themesharing.ThemeTransferSchema
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StudioDeliveryTest {
    @get:Rule val temp = TemporaryFolder()
    private val draft = ThemeStudioDraft(ThemeScriptBundle(ThemeScriptManifest(1, "assets/app.js"), ThemeScriptDefaults.SOURCE, emptyMap()))
    private val editor = StudioEditors(Dispatchers.Unconfined)
    private var stored: ThemeScriptBundle? = null
    private var targetRevision = "T0"
    private var session: String? = null
    private var dirty = false
    private var failDark = false
    private var denied = false
    private var crashAfter = false
    private var conflict = false
    private var commits = 0
    private var exports = 0
    private var prepared = 0
    private var deleted = 0
    private val approvals = mutableListOf<String>()
    private val file get() = ThemeStudioDraftStore.fileFor(temp.root, "card:A")
    private val host = object : StudioProjectHost, StudioDeliveryPort, StudioAssetPort, StudioScriptRuntime {
        override suspend fun resolve(type: String, id: String?) = StudioBinding("card", id ?: "A", targetRevision,
            StudioDraftAccess.version(file), stored != null, StudioEditorStatus(session, dirty, false, dirty))
        override fun open(target: StudioBinding, params: JsonObject) = draft
        override fun source(input: JsonObject) = """{"apiVersion":1}"""
        override fun compile(source: String, file: String) = Unit
        override fun prepare(bundle: ThemeScriptBundle): (ThemeScriptAppearance) -> Unit = {}
        override suspend fun render(bundle: ThemeScriptBundle, environment: StudioRenderEnvironment, mode: String): ThemeScriptAppearance {
            if (mode == "dark" && failDark) throw ThemeScriptFailure(ThemeSourceDiagnostic(bundle.manifest.entry, "dark failed"))
            return bundle.manifest.appearance.forMode(mode)
        }
        override fun read(input: JsonObject, path: String, remainingBytes: Long): ByteArray = error("unexpected asset")
        override fun describe(path: String, bytes: ByteArray, verify: Boolean) = error("unexpected metadata")
        override fun display(action: String, project: String, revision: String, params: JsonObject, selected: List<StudioAsset>) = error("unexpected image")
        override fun authorize(action: String, details: JsonObject) {
            approvals.add(action)
            if (denied) reject("PERMISSION_DENIED", "denied")
        }
        override fun importProject(input: JsonObject): ThemeStudioDraft { assertEquals("android", input.text("kind")); return draft }
        override suspend fun saveStudio(target: StudioBinding, draft: ThemeStudioDraft, expected: String) =
            StudioDraftAccess.save(file, expected, draft, target.key, editor)
        override suspend fun stage(target: StudioBinding, bundle: ThemeScriptBundle, session: String): String {
            assertEquals(this@StudioDeliveryTest.session, session)
            this@StudioDeliveryTest.session = "S2"
            return "S2"
        }
        override fun previous() = stored
        override suspend fun active(target: StudioBinding) = false
        override suspend fun prepare(target: StudioBinding, next: ThemeScriptBundle?): StudioScriptWrite {
            val post = "T${++prepared}"
            return StudioScriptWrite(post, commit = {
                if (conflict) reject("TARGET_CONFLICT", "changed")
                stored = next; commits++; targetRevision = post
                if (crashAfter) reject("COMMIT_UNKNOWN", "lost readback")
            }, discard = { deleted++ })
        }
        override suspend fun export(target: StudioBinding, args: JsonObject, bundle: ThemeScriptBundle, dry: Boolean) = buildJsonObject {
            if (!dry) exports++
            put("exported", !dry); put("profile", args.text("profile"))
        }
    }
    private fun service() = StudioProjects(StudioVault(temp.root, fingerprint("owner")), host, "owner", host,
        StudioDebug(StudioAnalysis(host, host)) { target, _ -> StudioRenderEnvironment(target.targetRevision, ThemePreferenceValues(),
            ThemeScriptViewport(360f, 720f, 2f, 1f), "agent") }, delivery = host)
    private var time = 1000L
    private fun execute(action: String, body: JsonObject): JsonObject = runBlocking {
        service().execute(action, StudioProtocol.decode(action, body.toString()), time++)
    }
    private val project by lazy { execute("project_open", buildJsonObject { put("from", "blank"); put("request_id", "N") }) }
    private fun args(id: String, revision: String = targetRevision, extra: JsonObjectBuilder.() -> Unit = {}) = buildJsonObject {
        put("project_id", project.getValue("project_id")); put("expected_revision", project.getValue("revision"))
        put("request_id", id); put("expected_target_revision", revision); extra()
    }
    private fun save(id: String, version: String) = JsonObject((args(id) - "expected_target_revision") + buildJsonObject {
        put("destination", "studio"); put("expected_studio_revision", version)
    })
    private fun fail(code: String, action: String, args: JsonObject) = assertEquals(code,
        assertThrows(StudioFailure::class.java) { execute(action, args) }.code)
    @Test fun allPublishedNamesReachDispatch() {
        assertEquals(StudioProtocol.actions.keys, StudioCommands.available)
        assertEquals(32, StudioCommands.specs.size)
    }
    @Test fun dryRunCannotCreateBackupOrConsumeApproval() {
        val plan = execute("project_apply", args("D") { put("dry_run", true) })
        assertFalse(plan.flag("applied")); assertFalse("rollback_id" in plan); assertTrue(approvals.isEmpty())
        assertEquals(0, prepared); assertNull(stored)
        failDark = true
        fail("JS_RUNTIME", "project_apply", args("bad")); assertTrue(approvals.isEmpty())
        failDark = false; denied = true
        fail("PERMISSION_DENIED", "project_apply", args("denied")); assertEquals(0, prepared)
    }
    @Test fun applyReplayAndRollbackToDisabledPreservePrivateRevision() {
        val params = args("A")
        val first = execute("project_apply", params)
        assertTrue(first.flag("applied")); assertFalse(first.flag("active")); assertTrue(first.flag("verified"))
        assertEquals(first, execute("project_apply", params)); assertEquals(1, commits); assertEquals(1, approvals.size)
        assertFalse(execute("project_apply", args("same")).flag("changed")); assertEquals(1, commits)
        val rollback = args("B") { put("rollback_id", first.getValue("rollback_id")) }
        val result = execute("project_rollback", rollback)
        assertTrue(result.flag("restored")); assertNull(stored); assertEquals(project["revision"], result["revision"])
        assertEquals(result, execute("project_rollback", rollback)); assertEquals(2, commits)
        assertEquals(listOf("project_apply", "project_rollback"), approvals)
        fail("TARGET_CONFLICT", "project_rollback", args("C") { put("rollback_id", first.getValue("rollback_id")) })
    }
    @Test fun independentBackupSurvivesCleanupAndSubsequentWrites() {
        val old = draft.bundle.copy(source = draft.bundle.source + "\n// 旧脚本")
        stored = old
        val first = execute("project_apply", args("new"))
        execute("project_save", JsonObject(args("keep") - "expected_target_revision"))
        execute("project_rollback", args("restore") { put("rollback_id", first.getValue("rollback_id")) })
        assertTrue(old.sameContent(checkNotNull(stored)))
    }
    @Test fun interruptedReceiptIsRecoveredByBoundTargetReadback() {
        crashAfter = true
        val args = args("write")
        fail("COMMIT_UNKNOWN", "project_apply", args)
        assertEquals(0, deleted); assertEquals(1, commits)
        val replay = execute("project_apply", args)
        assertEquals(targetRevision, replay.text("target_revision")); assertEquals(1, commits); assertTrue(replay.flag("verified"))
    }
    @Test fun lateConflictDiscardsStagedFileNotUserData() {
        conflict = true
        fail("TARGET_CONFLICT", "project_apply", args("late"))
        assertEquals(1, deleted); assertNull(stored); assertEquals(0, commits)
        fail("TARGET_CONFLICT", "project_apply", args("old", "T-other"))
        fail("PREVIEW_STALE", "project_apply", args("preview") { put("preview_id", "other") })
        assertEquals(1, prepared)
    }
    @Test fun restoreCannotUseOtherProjectOrExpiredBackup() {
        val id = execute("project_apply", args("apply")).getValue("rollback_id")
        val other = execute("project_open", buildJsonObject { put("from", "blank"); put("request_id", "other") })
        fail("HISTORY_EXPIRED", "project_rollback", args("cross") {
            put("project_id", other.getValue("project_id")); put("expected_revision", other.getValue("revision")); put("rollback_id", id)
        })
        time += 8L * 24 * 60 * 60 * 1000
        fail("HISTORY_EXPIRED", "project_rollback", args("expired") { put("rollback_id", id) })
    }
    @Test fun studioSaveReloadsCleanEditorAndRejectsStaleManualSave() {
        var reloads = 0
        var busy = true
        val unregister = editor.watch("card:A", { busy }) { reloads++ }
        fail("EDITOR_DIRTY", "project_save", save("blocked", "absent")); assertFalse(file.exists())
        busy = false
        val result = execute("project_save", save("save", "absent"))
        assertEquals(1, reloads); assertTrue(file.isFile); assertEquals(StudioDraftAccess.version(file), result.text("studio_revision"))
        assertEquals(result, execute("project_save", save("save", "absent"))); assertEquals(1, reloads)
        val error = assertThrows(StudioFailure::class.java) { runBlocking { StudioDraftAccess.save(file, "absent", draft) } }
        assertEquals("STUDIO_CONFLICT", error.code)
        val manual = draft.copy(bundle = draft.bundle.copy(source = draft.bundle.source + "\n// 手工编辑"))
        runBlocking { StudioDraftAccess.save(file, result.text("studio_revision")!!, manual) }
        fail("STUDIO_CONFLICT", "project_save", save("old", result.text("studio_revision")!!))
        assertEquals(manual.bundle.source, ThemeStudioDraftStore.read(file).bundle.source); unregister()
    }
    @Test fun onlineStageRequiresSessionAndDoesNotPersistScript() {
        val params = args("stage") { put("expected_session_revision", "S1") }
        fail("SESSION_UNAVAILABLE", "project_stage", params)
        session = "S0"; fail("SESSION_CONFLICT", "project_stage", params)
        dirty = true; fail("EDITOR_DIRTY", "project_apply", args("dirty"))
        dirty = false; session = "S1"
        val result = execute("project_stage", params)
        assertEquals("S2", result.text("session_revision")); assertFalse(result.flag("applied")); assertNull(stored)
        assertEquals(result, execute("project_stage", params))
    }
    @Test fun importAndTargetExportHaveDistinctApprovalsAndReceipts() {
        val body = buildJsonObject {
            put("request_id", "import"); putJsonObject("from") { put("kind", "android"); put("path", "/sdcard/Download/theme.oktheme") }
        }
        val opened = execute("project_import", body)
        assertEquals("import", opened.text("origin")); assertEquals(opened, execute("project_import", body)); assertNull(stored)
        val request = args("export") {
            put("profile", "target"); put("name", "sample"); put("author", "test")
            putJsonObject("destination") { put("kind", "artifact"); put("filename", "test.oktheme") }
        }
        val plan = JsonObject(request + ("dry_run" to JsonPrimitive(true)))
        assertFalse(execute("project_export", plan).flag("exported")); assertEquals(0, exports); assertTrue(approvals.isEmpty())
        val result = execute("project_export", request)
        assertEquals(result, execute("project_export", request)); assertEquals(1, exports); assertEquals(listOf("project_export"), approvals)
    }
    @Test fun neutralArchiveRoundTripsUsingProductionSchemaAndZip() {
        val stage = temp.newFolder()
        val (manifest, files) = ThemeScriptBundleStore.exportFiles(draft.bundle, stage)
        val document = ThemeTransferSchema.create("Studio", "Test", ThemePreferenceValues.defaultVisual(), ChatLayoutSettings(), true, manifest)
        val archive = temp.newFile("project.oktheme")
        archive.outputStream().use { ThemeArchive.write(it, document, files) }
        val folder = File(temp.root, "unpack")
        ThemeArchive.read(archive, folder).use { opened ->
            assertTrue(opened.document.values.strings.keys.intersect(ThemeTransferSchema.assetKeys).isEmpty())
            val actual = ThemeScriptBundleStore.fromFiles(checkNotNull(opened.document.script), opened.assets)
            assertTrue(draft.bundle.sameContent(actual))
        }
        assertFalse(folder.exists())
    }
}

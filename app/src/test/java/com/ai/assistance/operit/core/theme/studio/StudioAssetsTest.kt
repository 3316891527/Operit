package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.core.tools.commands.studio.StudioCommands
import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.*
import com.ai.assistance.operit.data.theme.studio.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

class StudioAssetsTest {
    @get:Rule val temp = TemporaryFolder()
    private val original = ThemeStudioDraft(ThemeScriptBundle(ThemeScriptManifest(1, "assets/code/app.js"), ThemeScriptDefaults.SOURCE, emptyMap()))
    private val gif = Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw==")
    private val font = byteArrayOf(0,1,0,0,0,1,0,0,0,0,0,0)
    private val sample = """{"items":[{"asset_id":"star","path":"assets/images/star.gif","from":{"kind":"attachment","id":"gif"}}]}"""
    private val remove = """{"asset_ids":["star"]}"""
    private var reads = 0
    private var renders = 0
    private val port = object : StudioAssetPort {
        override fun read(input: JsonObject, path: String, remainingBytes: Long): ByteArray {
            reads++
            return when (input.text("id")) {
                "gif" -> gif.copyOf()
                "font" -> font.copyOf()
                "bad" -> byteArrayOf(1,2)
                else -> reject("SOURCE_UNAVAILABLE", "Test source unavailable")
            }
        }
        override fun describe(path: String, bytes: ByteArray, verify: Boolean) = buildJsonObject { put("verified", verify) }
        override fun display(action: String, project: String, revision: String, params: JsonObject, selected: List<StudioAsset>): JsonObject {
            renders++
            return buildJsonObject { put("ids", selected.map { it.id }.strings()); put("revision", revision) }
        }
    }
    private val host = object : StudioProjectHost {
        override suspend fun resolve(type: String, id: String?) = StudioBinding("card", "A", "T1", "absent", false)
        override fun open(target: StudioBinding, params: JsonObject) = original
        override fun source(input: JsonObject): String = error("Unexpected input")
    }
    private fun service() = StudioProjects(StudioVault(temp.root, fingerprint("owner")), host, "owner", port)
    private fun body(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun apply(name: String, args: String, base: ThemeStudioDraft = original): SourceEdit {
        val params = JsonObject(body(args) + body("""{"project_id":"P","request_id":"N","expected_revision":"R"}"""))
        return StudioBatch.run(base, name, StudioProtocol.decode(name, params.toString()), port, host::source)
    }
    private fun imported() = apply("asset_import", sample).draft
    private fun query(draft: ThemeStudioDraft, name: String, args: String): JsonObject {
        val json = JsonObject(body(args) + ("project_id" to JsonPrimitive("P")))
        return StudioAssets.query(name, "P", "R", StudioProtocol.decode(name, json.toString()), draft, "C", port)
    }

    @Test fun metadataDoesNotSendImagesOrReadOtherInputs() {
        val draft = imported()
        val list = query(draft, "asset_list", """{"kind":"animated"}""")
        assertEquals("image/gif", list.getValue("assets").jsonArray.single().jsonObject.text("mime"))
        assertEquals(listOf("assets/code", "assets/images").strings(), list["folders"])
        assertTrue(query(draft, "asset_list", """{"recursive":false}""").getValue("assets").jsonArray.isEmpty())
        assertEquals("unused", query(draft, "asset_info", """{"asset_id":"star"}""").text("usage"))
        assertEquals(0, renders); assertEquals(1, reads)
    }
    @Test fun onlySelectedProjectImagesReachDisplayPort() {
        val draft = imported()
        val view = query(draft, "asset_view", """{"asset_ids":["star"],"layout":"filmstrip","frames":3}""")
        assertEquals(listOf("star").strings(), view["ids"]); assertEquals("R", view.text("revision"))
        assertThrows(StudioFailure::class.java) { query(draft, "asset_view", """{"asset_ids":["other"]}""") }
        assertThrows(StudioFailure::class.java) { query(draft, "font_sample", remove) }
        assertEquals(1, renders)
    }
    @Test fun suppliedIdAndPathConflictsStopBeforeInput() {
        val draft = imported()
        for (request in listOf(sample, sample.replace("star.gif", "other.gif"), sample.replace("\"star\"", "\"sun\""))) {
            assertEquals("ASSET_EXISTS", assertThrows(StudioFailure::class.java) { apply("asset_import", request, draft) }.code)
        }
        assertEquals(1, reads)
    }
    @Test fun failedSecondImportLeavesNoFiles() {
        val items = """{"items":[{"asset_id":"a","path":"assets/a.gif","from":{"kind":"attachment","id":"gif"}},
            {"asset_id":"b","path":"assets/b.gif","from":{"kind":"attachment","id":"missing"}}]}"""
        assertEquals("SOURCE_UNAVAILABLE", assertThrows(StudioFailure::class.java) { apply("asset_import", items) }.code)
        assertEquals(2, reads); assertTrue(original.bundle.assets.isEmpty())
    }
    @Test fun moveAndReplacePreserveIdentity() {
        val draft = apply("asset_move", """{"asset_id":"star","path":"assets/star.gif"}""", imported()).draft
        assertEquals("assets/star.gif", draft.bundle.manifest.assets["star"])
        val same = apply("asset_replace", """{"asset_id":"star","from":{"kind":"attachment","id":"gif"}}""", draft)
        assertFalse(same.output.flag("changed"))
        assertThrows(StudioFailure::class.java) { apply("asset_replace", """{"asset_id":"star","from":{"kind":"attachment","id":"bad"}}""", draft) }
        assertArrayEquals(gif, draft.bundle.asset("star").bytes)
    }
    @Test fun folderMovesIncludeEntryAndBuffersWithoutRewritingJs() {
        val originalEntry = original.bundle.manifest.entry
        val draft = imported().copy(sourceFile = originalEntry, sources = mapOf(originalEntry to ThemeStudioSourceBuffer("x", "y")))
        val result = apply("folder_edit", """{"op":"move","path":"assets/code","to":"assets/new/code"}""", draft)
        val entry = "assets/new/code/app.js"
        assertEquals(entry, result.draft.sourceFile); assertEquals(entry, result.draft.bundle.manifest.entry)
        assertEquals("y", result.draft.sources.getValue(entry).text)
        assertEquals(draft.bundle.source, result.draft.bundle.source)
        val moved = apply("folder_edit", """{"op":"move","path":"assets/images","to":"assets/art"}""", result.draft)
        assertEquals("assets/art/star.gif", moved.draft.bundle.asset("star").path)
    }
    @Test fun onlyEmptyFoldersCanBeRemovedAndRootCannotMove() {
        val draft = imported()
        for (op in listOf("""{"op":"move","path":"assets","to":"assets/child"}""",
            """{"op":"move","path":"assets/images","to":"assets/images/new"}""",
            """{"op":"delete","path":"assets/images"}""")) assertThrows(StudioFailure::class.java) { apply("folder_edit", op, draft) }
        val folder = apply("folder_edit", """{"op":"create","path":"assets/empty"}""", draft)
        val deleted = apply("folder_edit", """{"op":"delete","path":"assets/empty"}""", folder.draft)
        assertEquals(draft.bundle.manifest, deleted.draft.bundle.manifest)
    }
    @Test fun dynamicUseAndDryRunNeverDeleteSilently() {
        val imported = imported()
        val custom = imported.copy(bundle = imported.bundle.copy(source = "module.exports={};"))
        val plan = apply("asset_delete", """{"asset_ids":["star"],"dry_run":true}""", custom)
        assertSame(custom, plan.draft); assertFalse(plan.output.flag("changed"))
        assertEquals("unknown", plan.output.getValue("blockers").jsonArray.single().jsonObject.text("usage"))
        assertEquals("ASSET_IN_USE", assertThrows(StudioFailure::class.java) { apply("asset_delete", remove, custom) }.code)
        assertTrue(apply("asset_delete", remove, imported).draft.bundle.assets.isEmpty())
        assertArrayEquals(gif, imported.bundle.asset("star").bytes)
    }
    @Test fun importAndReferenceCanBeResolvedTogether() {
        val addFont = """{"action":"asset_import","params":{"items":[{"asset_id":"hand","path":"assets/fonts/hand.ttf","from":{"kind":"attachment","id":"font"}}]}}"""
        val style = """{"action":"source_patch","params":{"file":"theme.json","edits":[{"op":"set","path":["typography","family"],"value":"asset:hand"}]}}"""
        for (order in listOf("$addFont,$style", "$style,$addFont")) {
            val result = apply("batch_edit", """{"steps":[$order]}""")
            assertEquals("asset:hand", result.draft.bundle.manifest.appearance.typography.family)
            val info = query(result.draft, "asset_info", """{"asset_id":"hand"}""")
            assertEquals("used", info.text("usage")); assertTrue(info.getValue("references").jsonArray.isNotEmpty())
            assertEquals("ASSET_IN_USE", assertThrows(StudioFailure::class.java) {
                apply("asset_delete", """{"asset_ids":["hand"]}""", result.draft)
            }.code)
            assertEquals(listOf("hand").strings(), query(result.draft, "font_sample", """{"asset_ids":["hand"]}""")["ids"])
        }
    }
    @Test fun deniedBatchStepDoesNotStartTransaction() {
        val payload = """{"project_id":"P","expected_revision":"R","request_id":"N","steps":[{"action":"asset_import","params":$sample}]}"""
        val env = StudioEnvironment("C", "A", StudioCommands.available, false, false, emptySet(), { error("unexpected") },
            authorizeStep = { _, _ -> false })
        val command = AITool("theme_studio_batch_edit", listOf(ToolParameter("params", payload)))
        val result = StudioCommands.execute(command, env) { error("No storage access") }
        assertFalse(result.success); assertTrue(result.error.orEmpty().startsWith("PERMISSION_DENIED")); assertEquals(0, reads)
    }
    @Test fun singleAtomicVersionAndIdempotentReceipt() = runBlocking {
        val created = service().execute("project_open", body("""{"from":"blank","request_id":"open"}"""))
        val pid = created.text("project_id")
        val header = """"project_id":"$pid","expected_revision":"${created.text("revision")}","request_id":"edit""""
        val steps = """{"action":"asset_import","params":$sample},{"action":"asset_move","params":{"asset_id":"star","path":"assets/ok.gif"}}"""
        val request = body("""{$header,"steps":[$steps]}""")
        val bad = body(request.toString().replace("assets/ok.gif", "assets/code/app.js"))
        val error = try { service().execute("batch_edit", bad); error("Expected rejection") } catch (e: StudioFailure) { e }
        assertEquals(1, error.details.number("step_index"))
        val args = body("""{"project_id":"$pid"}""")
        assertEquals(created["revision"], service().execute("project_show", args)["revision"])
        val applied = service().execute("batch_edit", request)
        assertEquals(applied, service().execute("batch_edit", request)); assertEquals(2, reads)
        assertEquals(2, service().execute("history_list", args).getValue("entries").jsonArray.size)
        val assets = service().execute("asset_list", args).getValue("assets").jsonArray
        assertEquals("assets/ok.gif", assets.single().jsonObject.text("path"))
        val changes = service().execute("history_diff", JsonObject(args + ("from_revision" to created.getValue("revision"))))
        val metadata = changes.getValue("asset_changes").jsonArray.single().jsonObject
        assertEquals("assets/ok.gif", metadata.text("after_path")); assertEquals(gif.size, metadata.number("after_bytes"))
        assertFalse(changes.toString().contains(Base64.getEncoder().encodeToString(gif)))
    }
}

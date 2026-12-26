package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.resources.theme.ThemeScriptBundle
import com.ai.assistance.operit.data.theme.script.ThemeScriptDefaults
import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraft
import com.ai.assistance.operit.data.theme.studio.ThemeStudioDraftStore
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StudioSourcesTest {
    @get:Rule val temp = TemporaryFolder()
    private val original = ThemeStudioDraft(ThemeScriptBundle(ThemeScriptManifest(1, "assets/app.js"), ThemeScriptDefaults.SOURCE, emptyMap()))
    private fun edit(text: String, file: String = "theme.json", keep: Boolean = false, draft: ThemeStudioDraft = original) =
        StudioSources.edit(draft, buildJsonObject { put("file", file); put("text", text); put("keep_invalid", keep) }) { error("unexpected input") }
    private fun read(draft: ThemeStudioDraft, file: String, view: String = "text") = StudioSources.read(draft,
        buildJsonObject { put("file", file); put("view", view) }, "C/R1")
    private fun patch(source: String, operations: String) = StudioPatch.apply("theme.json", source, Json.parseToJsonElement(operations).jsonArray)

    @Test fun dottedTargetsAndArrayOperations() {
        val result = patch("""{"icons":{},"items":[1,2]}""", """[
            {"op":"set","path":["icons","composer.send","asset"],"value":"paper"},
            {"op":"test","path":["items",1],"value":2},
            {"op":"insert","path":["items"],"index":2,"value":3},
            {"op":"set","path":["items",0],"value":null},
            {"op":"remove","path":["items",1]}]""")
        assertEquals("""{"icons":{"composer.send":{"asset":"paper"}},"items":[null,3]}""", result)
    }
    @Test fun onlyKnownMissingParentsAreCreated() {
        val valid = patch("""{"apiVersion":1}""", """[{"op":"set","path":["surfaces","assistantMessage","shape","radius"],"value":24}]""")
        val result = edit(valid)
        assertEquals(24f, result.draft.bundle.manifest.appearance.surfaces.getValue("assistantMessage").shape!!.radius)
        assertEquals(setOf("theme.json", "manifest.json"), result.output.getValue("changed_files").jsonArray.map { it.jsonPrimitive.content }.toSet())
        for (source in listOf("{}", """{"unknown":null}""")) assertThrows(StudioFailure::class.java) {
            patch(source, """[{"op":"set","path":["unknown","x"],"value":1}]""")
        }
    }
    @Test fun cannotPatchNullOrIndexesByString() {
        for (path in listOf("[\"list\",\"0\"]", "[\"list\",1]", "[\"list\",0,\"x\"]")) {
            assertThrows(StudioFailure::class.java) { patch("""{"list":[null]}""", """[{"op":"set","path":$path,"value":1}]""") }
        }
    }
    @Test fun noPartialChangesOnFailedTest() {
        val e = assertThrows(StudioFailure::class.java) {
            patch("{}", """[{"op":"set","path":["a"],"value":1},{"op":"test","path":["a"],"value":"1"}]""")
        }
        assertEquals("PATCH_TEST_FAILED", e.code); assertEquals(1, e.details.number("edit_index"))
    }
    @Test fun linePatchesKeepMixedSeparatorsAndEmptyLastLine() {
        val source = "first\r\n second\rlast\n"
        val edits = """[{"op":"replace_lines","start_line":2,"end_line":3,"old":" second\rlast","new":"🌙"},
            {"op":"replace_lines","start_line":3,"end_line":3,"old":"","new":"end"}]"""
        assertEquals("first\r\n🌙\nend", patch(source, edits))
        val ambiguous = assertThrows(StudioFailure::class.java) { patch("aaa", """[{"op":"replace_text","old":"aa","new":"!"}]""") }
        assertEquals("PATCH_AMBIGUOUS", ambiguous.code)
    }
    @Test fun pendingCanBeSavedButBlocksCompetingView() {
        val bad = "{\r\n  \"apiVersion\": }"
        val e = assertThrows(StudioFailure::class.java) { edit(bad) }
        assertEquals(2, e.details.getValue("diagnostics").jsonArray.single().jsonObject.number("line"))
        val result = edit(bad, keep = true)
        assertFalse(result.output.flag("valid")); assertEquals(original.bundle, result.draft.bundle)
        val file = ThemeStudioDraftStore.fileFor(temp.root, "card:synthetic")
        ThemeStudioDraftStore.write(file, result.draft)
        val restored = ThemeStudioDraftStore.read(file)
        assertEquals(bad, read(restored, "theme.json").text("text"))
        assertNotEquals(bad, read(restored, "theme.json", "canonical").text("text"))
        assertEquals("VIEW_CONFLICT", assertThrows(StudioFailure::class.java) { edit("{}", "manifest.json", draft = restored) }.code)
        assertTrue(edit("""{"apiVersion":1}""", draft = restored).output.flag("valid"))
    }
    @Test fun keepInvalidDoesNotGrantPathsAssetsOrOversize() {
        for (bad in listOf("""{"apiVersion":1,"entry":"assets/../a.js"}""",
            """{"apiVersion":1,"entry":"assets/app.js","assets":{"bad":"assets/bad.png"}}""")) {
            assertThrows(StudioFailure::class.java) { edit(bad, "manifest.json", true) }
        }
        assertEquals("RESOURCE_LIMIT", assertThrows(StudioFailure::class.java) { edit("x".repeat(131073), keep = true) }.code)
    }
    @Test fun entryRenameRetainsJsAndRejectsOldFile() {
        val draft = edit("""{"apiVersion":1,"entry":"assets/custom.js"}""", "manifest.json").draft
        assertEquals(original.bundle.source, read(draft, "assets/custom.js").text("text"))
        assertThrows(StudioFailure::class.java) { read(draft, "assets/app.js") }
    }
    @Test fun staleCursorAndSurrogatePairBoundary() {
        val raw = "a".repeat(16383) + "🌙end"
        val draft = original.copy(bundle = original.bundle.copy(source = raw))
        val first = read(draft, "assets/app.js")
        assertEquals(16383, first.number("bytes")); assertFalse(first.flag("complete"))
        val args = buildJsonObject { put("file", "assets/app.js"); put("cursor", first.getValue("next_cursor")) }
        val last = StudioSources.read(draft, args, "C/R1")
        assertEquals(raw, first.text("text") + last.text("text")); assertTrue(last.flag("complete"))
        assertThrows(StudioFailure::class.java) { StudioSources.read(draft, args, "C/R2") }
    }
    @Test fun exactTextAndCanonicalInvalidation() {
        val first = edit("  {\"apiVersion\":1} \n")
        assertEquals("  {\"apiVersion\":1} \n", read(first.draft, "theme.json").text("text"))
        val manifest = """{"apiVersion":1,"entry":"assets/app.js","appearance":{"apiVersion":1,"typography":{"family":"serif"}}}"""
        val next = edit(manifest, "manifest.json", draft = first.draft).draft
        val updated = read(next, "theme.json")
        assertTrue(updated.flag("canonical_changed")); assertTrue(updated.text("text")!!.contains("serif"))
        assertFalse(edit(manifest, "manifest.json", draft = next).output.flag("changed"))
    }
}

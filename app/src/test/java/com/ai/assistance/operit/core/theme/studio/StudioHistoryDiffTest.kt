package com.ai.assistance.operit.core.theme.studio

import com.ai.assistance.operit.data.theme.script.ThemeScriptManifest
import com.ai.assistance.operit.data.theme.studio.StudioHistorySide
import com.ai.assistance.operit.data.theme.studio.ThemeStudioSourceBuffer
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class StudioHistoryDiffTest {
    private fun side(version: String, text: String, js: String = "code") = StudioHistorySide(
        version, ThemeScriptManifest(1, "assets/app.js"), js,
        mapOf("theme.json" to ThemeStudioSourceBuffer("", text, pending = true)), emptyMap(),
    )
    private fun diff(a: StudioHistorySide, b: StudioHistorySide, args: String = "{}") =
        StudioHistoryDiff.compare(a, b, Json.parseToJsonElement(args).jsonObject, "test")

    @Test fun selectorDistinguishesKeyWithDotsAndArrayIndex() {
        val before = side("R1", """{"icons":{"composer.send":[1,null]},"ignored":1}""")
        val after = side("R2", """{"icons":{"composer.send":[1,"★"]},"ignored":2}""")
        val path = """["icons","composer.send",1]"""
        val result = diff(before, after, """{"path":$path}""")
        val change = result.getValue("json_changes").jsonArray.single().jsonObject
        assertEquals(JsonNull, change["before"]); assertEquals("★", change.text("after"))
        assertEquals(Json.parseToJsonElement(path), change["path"])
        assertFalse(result.toString().contains("ignored"))
    }
    @Test fun jsDiffFindsChangedLinesAndKeepsLineEndings() {
        val a = side("A", "{}", "one\r\ntwo\nthree")
        val b = side("B", "{}", "one\r\n🌙\r\nthree")
        val hunk = diff(a, b).getValue("text_hunks").jsonArray.single().jsonObject
        assertEquals(2, hunk.number("start_line")); assertEquals(listOf("two\n").strings(), hunk["before"])
        assertEquals(listOf("🌙\r\n").strings(), hunk["after"])
    }
    @Test fun pendingInvalidJsonIsTextNotTheLastGoodManifest() {
        val a = side("A", "{")
        val b = side("B", "{}")
        assertEquals(1, diff(a, b).getValue("text_hunks").jsonArray.size)
        assertThrows(StudioFailure::class.java) { diff(a, b, """{"path":[]}""") }
    }
    @Test fun cursorCannotBeUsedForAnotherHistoryPair() {
        val a = side("A", "[]"); val b = side("B", (1..21).toList().toString())
        val first = diff(a, b); val cursor = first.getValue("next_cursor")
        val args = """{"cursor":$cursor}"""
        assertEquals(20, first.getValue("json_changes").jsonArray.size)
        assertEquals(1, diff(a,b,args).getValue("json_changes").jsonArray.size)
        assertEquals("CURSOR_STALE", assertThrows(StudioFailure::class.java) { diff(a, b.copy(revision = "C"), args) }.code)
    }
}

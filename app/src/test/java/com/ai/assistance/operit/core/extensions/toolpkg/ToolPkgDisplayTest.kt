package com.ai.assistance.operit.core.extensions.toolpkg

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ToolPkgDisplayTest {
    private val batch = """{"programs":[{"rules":[{"kinds":["markdown"],"pattern":"(a_)","replacement":"[$1]","flags":"gi","trimStrings":["_"]}]}],"messagePrograms":[0,0]}"""
    @Test fun captureAndScope() {
        val rules = ToolPkgTextProgram.compileBatch(JSONObject(batch), 2)
        assertEquals("[a] [A]", rules.last().apply("markdown", "a_ A_"))
        assertEquals("a_", rules.first().apply("thinking", "a_"))
    }
    @Test fun malformedBatchNeverPublishes() {
        for (invalid in listOf(batch.replace("[0,0]", "[0]"), batch.replace("gi", "gg"),
            batch.replace("markdown", "tool_call"), batch.replace("(a_)", "a*"))) {
            assertTrue(runCatching { ToolPkgTextProgram.compileBatch(JSONObject(invalid), 2) }.isFailure)
        }
    }
}

package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.rendering

import com.ai.assistance.operit.util.toolmarkup.ToolResultMarkup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResultRenderStateTest {
    private fun pending(raw: String) {
        val state = parseToolResultForRender(raw)
        assertFalse(state.isClosed)
        assertFalse(state.isSuccess)
        assertEquals("", state.status)
        assertEquals("", state.resultContent)
    }

    @Test fun everyPrefixWaitsForTheMatchingOuterTag() {
        for (tag in listOf("tool_result", "tool_result_aB19_x")) {
            val body = "<file-diff><![CDATA[<content>示例</content>]]></file-diff><br/>"
            val full = "<$tag name=\"apply_file\" status=\"success\"><content> $body </content></$tag>"
            for (i in full.indices) pending(full.take(i))
            val state = parseToolResultForRender(full)
            assertEquals("apply_file", state.toolName)
            assertTrue(state.isSuccess)
            assertEquals(body, state.resultContent)
        }
    }

    @Test fun mismatchedTruncatedAndMixedInputCannotPublishAResult() {
        val start = "<tool_result_x name=\"read\" status=\"error\"><content><br/>"
        val block = "$start</content></tool_result_x>"
        for (raw in listOf(start, "$start</tool_result_y>", block + block, "<tool_result_x/>$block", block + "正文")) {
            pending(raw)
            assertThrows(IllegalArgumentException::class.java) { ToolResultMarkup.contentFromBlock(raw) }
        }
        val error = parseToolResultForRender(block)
        assertTrue(error.isClosed)
        assertFalse(error.isSuccess)
        assertEquals("error", error.status)
        assertEquals("<br/>", error.resultContent)
    }

    @Test fun completeEmptyLegacyAndErrorResultsRetainTheirMeaning() {
        for (raw in listOf("<tool_result/>", "<tool_result_x name=\"read\" />", "<tool_result><content></content></tool_result>")) {
            val empty = parseToolResultForRender(raw)
            assertTrue(empty.isSuccess)
            assertEquals("", empty.resultContent)
        }
        val raw = "<tool_result name=\"real\" status=\"error\"><error>status=\"success\"</error></tool_result>"
        val error = parseToolResultForRender(raw)
        assertTrue(error.isClosed)
        assertFalse(error.isSuccess)
        assertEquals("real", error.toolName)
        assertEquals("<error>status=\"success\"</error>", error.resultContent)
        assertEquals("旧正文", parseToolResultForRender("<tool_result>旧正文</tool_result>").resultContent)
    }
}

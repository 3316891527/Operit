package com.ai.assistance.operit.core.chat.protocol

import com.ai.assistance.operit.util.stream.TextStreamEvent
import com.ai.assistance.operit.util.stream.TextStreamEventType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ToolResultDisplayBoundaryTest {
    private val head = "<tool_result_aB19 name=\"package_proxy\" status=\"success\"><content>"
    private val end = "</content></tool_result_aB19>"
    private val sample = "<meta provider='openai:responses_reasoning'>"
    private val protocol = "<meta provider=\"openai:responses_output_item\">不可见</meta>"
    private val next = "<tool_1emp name=\"read_file\">下一次</tool_1emp>"

    @Test fun terminalEchoCannotSwallowTheNextToolAtAnyChunkBoundary() {
        val prefix = head + "{\"command\":\"测试未闭合协议："
        val raw = prefix + sample + "片段\"}" + end + protocol + next
        val expected = prefix + end + next
        for (cut in 0..raw.length) {
            val state = RevisableTextDisplayState()
            val text = state.append(raw.take(cut)) + state.append(raw.drop(cut))
            assertEquals("切分位置 $cut", expected, text)
            assertEquals("", state.finish())
        }
        assertEquals(expected, protocolMetaDisplayText(raw))
    }

    @Test fun matchingOuterTagIsRequiredAndItsWrapperMustSurvive() {
        for (tag in listOf("tool_result", "tool_result_9R_x")) {
            for (wrapper in listOf("", "content", "error")) {
                val start = "<$tag>" + when (wrapper) {
                    "error" -> "<content><error>"
                    "content" -> "<content>"
                    else -> ""
                }
                val close = when (wrapper) {
                    "error" -> "</error></content>"
                    "content" -> "</content>"
                    else -> ""
                } + "</$tag>"
                val body = "隐藏</content></tool_result_other>仍隐藏"
                val filter = ProtocolMetaDisplayFilter()
                val raw = start + sample + body + close + protocol + next
                val live = raw.map { filter.append(it.toString()) }.joinToString("")
                assertEquals(start + close + next, live)
                assertEquals("", filter.finish())
            }
        }
    }

    @Test fun incompleteAttributesCannotConsumeTheEnvelope() {
        val filter = ProtocolMetaDisplayFilter()
        assertEquals(head, filter.append(head + "<meta provider='openai:responses_reasoning' note=\"未闭合"))
        assertEquals(end + next, filter.append(end + protocol + next))
    }

    @Test fun rollbackInClosingTagReinstatesThePartiallyMatchedEnvelope() {
        val state = RevisableTextDisplayState()
        val prefix = head + sample + "片段" + end.take(15)
        assertEquals(head, state.append(prefix))
        state.apply(TextStreamEvent(TextStreamEventType.SAVEPOINT, "s", prefix.length))
        val discarded = end.drop(15) + "失败"
        state.append(discarded)
        assertEquals(head, state.apply(TextStreamEvent(TextStreamEventType.ROLLBACK, "s", prefix.length, discarded.length)))
        assertEquals(end + next, state.append(end.drop(15) + protocol + next))
        assertEquals(head + end + next, state.visibleContent())
    }

    @Test fun closedMetadataAndOrdinaryMarkupHaveUnchangedSemantics() {
        val normal = "<meta provider='other'>可见</meta>"
        val filter = ProtocolMetaDisplayFilter()
        assertEquals(head + normal + end + next, filter.append(head + protocol + normal + end + protocol + next))
        val outside = ProtocolMetaDisplayFilter()
        assertEquals("", outside.append(sample + "隐藏" + end + "不可见"))
        assertEquals(next, outside.append("</meta>" + next))
        assertFalse(outside.finish().contains("不可见"))
    }
}

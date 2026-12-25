package com.ai.assistance.operit.ui.features.conversation.chat.modules.messages.rendering

import com.ai.assistance.operit.core.chat.protocol.StreamingJsonXmlConverter
import com.ai.assistance.operit.core.chat.protocol.XmlEscaper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolArgumentProgressTest {
    private val path = """<param name="path">"""
    private val target = """<param name="tool_name">super_admin:terminal</param>"""
    private val params = """<param name="params">"""

    @Test fun oneByteIsEnoughForEveryDirectTool() {
        for (name in listOf("read_file", "create_file", "edit_file", "apply_file", "super_admin:terminal", "demo")) {
            val meter = ToolArgumentCounter(name)
            assertEquals(0L, meter.measure(path))
            assertEquals(1L, meter.measure(path + "a"))
            assertEquals(1L, meter.measure(path + "a</param>"))
        }
    }

    @Test fun utf8ValuesDoNotIncludeNamesMarkupOrDoubleDecodedEntities() {
        val first = "文📦&lt;\n "
        val second = "a<b>\"'"
        val xml = path + XmlEscaper.escape(first) + "</param>\n  " + params + XmlEscaper.escape(second) + "</param>"
        val meter = ToolArgumentCounter("create_file")
        var count = 0L
        for (end in 0..xml.length) {
            val prefix = xml.take(end)
            val next = meter.measure(prefix)
            assertTrue(prefix, next >= count)
            assertEquals(prefix, ToolArgumentCounter("create_file").measure(prefix), next)
            count = next
        }
        assertEquals((first + second).toByteArray().size.toLong(), count)
    }

    @Test fun aSplitCdataBodyRetainsLiteralMarkupAndExcludesItsDelimiters() {
        val value = "<br/></param>中文"
        val xml = path + "<![CDATA[$value]]></param>"
        val meter = ToolArgumentCounter("read_file")
        for (end in 1..xml.length) meter.measure(xml.take(end))
        assertEquals(value.toByteArray().size.toLong(), meter.measure(xml))
    }

    @Test fun proxyCountsOnlyItsPayloadRegardlessOfFieldOrder() {
        for (name in listOf("proxy", "package_proxy")) {
            val meter = ToolArgumentCounter(name)
            val json = """{"command":"echo 中文"}"""
            val body = params + XmlEscaper.escape(json) + "</param>"
            val expected = json.toByteArray().size.toLong()
            assertEquals(0L, meter.measure(target))
            assertEquals(expected, meter.measure(target + body))
            assertEquals(expected, meter.measure(body + target))
            assertEquals("super_admin:terminal", toolDisplayName(name, target + body))
        }
    }

    @Test fun terminalGrowsBeforeTheCommandOrObjectCloses() {
        val parser = StreamingJsonXmlConverter()
        val meter = ToolArgumentCounter("package_proxy")
        val xml = StringBuilder("<tool_ab12 name=\"package_proxy\">")
        fun feed(delta: String): Long {
            parser.feed(delta).forEach { event ->
                xml.append(when (event) {
                    is StreamingJsonXmlConverter.Event.Tag -> event.text
                    is StreamingJsonXmlConverter.Event.Content -> event.text
                })
            }
            return meter.measure(xml.toString())
        }
        val first = feed("{\"tool_name\":\"super_admin:terminal\",\"params\":{\"command\":\"echo ")
        assertTrue(first > 0)
        assertEquals(first + 3, feed("中"))
        assertEquals(first + 4, feed("&"))
        assertTrue(parser.hasUnfinishedParam())
        assertEquals(first + 6, feed("\"}}"))
        assertFalse(parser.hasUnfinishedParam())
        assertFalse(isToolRequestClosed(xml.toString()))
        assertTrue(isToolRequestClosed("$xml</tool_ab12>"))
    }

    @Test fun rollbackAndReplacementUseOnlyTheCurrentSnapshot() {
        val meter = ToolArgumentCounter("read_file")
        assertEquals(3L, meter.measure(path + "abc"))
        assertEquals(9L, meter.measure(path + "新内容"))
        assertEquals(3L, meter.measure(path + "新"))
        assertEquals(3L, meter.measure(path + "新"))
        assertEquals(0L, meter.measure(""))
        assertEquals(1L, meter.measure(path + "b"))
    }

    @Test fun longProxyPayloadMatchesSingleSnapshotAndDoesNotLeakIntoTheNextCall() {
        val meter = ToolArgumentCounter("package_proxy")
        val chunk = "大段命令<&>📦 ".repeat(256)
        val xml = StringBuilder(target + params)
        val bytes = chunk.toByteArray().size.toLong()
        repeat(48) { index ->
            xml.append(XmlEscaper.escape(chunk))
            assertEquals(bytes * (index + 1), meter.measure(xml.toString()))
        }
        assertEquals(bytes * 48, ToolArgumentCounter("package_proxy").measure(xml.toString()))
        assertEquals(0L, meter.measure("<params>ignored</params>" + target))
        assertEquals(2L, meter.measure(target + params + "{}"))
    }

    @Test fun onlyTheRequestBoundaryRestoresTheSummary() {
        val start = "<tool_1234 name=\"read_file\">"
        assertFalse(isToolRequestClosed(start + path + "<br/>"))
        assertFalse(isToolRequestClosed(start + path + "x</param></tool>"))
        assertTrue(isToolRequestClosed(start + path + "x</param></tool_1234>\n"))
        assertTrue(isToolRequestClosed("<tool name=\"a2ui_catalog\"/>"))
        assertTrue(isToolRequestClosed("<tool name=\"x\"></tool>"))
    }
}

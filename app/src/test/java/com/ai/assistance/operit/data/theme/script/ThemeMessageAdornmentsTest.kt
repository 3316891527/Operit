package com.ai.assistance.operit.data.theme.script

import com.ai.assistance.operit.data.theme.script.authoring.ThemeContractException
import org.junit.Assert.*
import org.junit.Test

class ThemeMessageAdornmentsTest {
    private fun node(
        id: String = "tag", target: String = "aiMessage", position: String = "bottom",
        text: String = "[\"文字\"]", extra: String = "",
    ) = """{"id":"$id","type":"text","target":"$target","position":"$position","text":$text$extra}"""

    private fun decode(vararg nodes: String) = ThemeMessageAdornments.decode(nodes.joinToString(",", "[", "]"))
    private fun invalid(field: String, vararg nodes: String) {
        val error = assertThrows(ThemeContractException::class.java) { decode(*nodes) }
        assertEquals(error.message, field, error.path.lastOrNull())
    }

    @Test fun emptyAndStaticDoNotSubscribe() {
        assertSame(ThemeMessageAdornments.Empty, decode())
        val result = decode(node())
        assertFalse(result.needsUser || result.needsAi || result.needsReply || result.systemZone)
        assertNull(result.tickMillis)
        assertEquals("center", result[AdornmentTarget.AiMessage].single().alignment)
        assertTrue(result[AdornmentTarget.AiAvatar].isEmpty())
    }

    @Test fun onlyBubblesHaveTwoSides() {
        for (target in AdornmentTarget.entries) {
            for (side in listOf("outerSide", "innerSide")) {
                val json = node(target = target.wire, position = side, extra = ",\"alignment\":\"bottom\"")
                if (target.avatar) invalid("position", json)
                else assertEquals("bottom", decode(json)[target].single().alignment)
            }
            for (position in listOf("top", "bottom")) {
                val anchored = decode(node(target = target.wire, position = position))
                assertEquals(position, anchored[target].single().position)
            }
        }
        invalid("target", node(target = "assistantMessage"))
        invalid("alignment", node(position = "innerSide", extra = ",\"alignment\":\"start\""))
        invalid("alignment", node(extra = ",\"alignment\":\"top\""))
    }

    @Test fun identityAndBoundsAreValidatedAtTheirPaths() {
        invalid("id", node(), node())
        invalid("id", node(id = "1x"))
        invalid("id", node(id = "a".repeat(65)))
        val accepted = decode(node(extra = """, "gap":32, "offset":{"x":-24,"y":24}, "style":{"color":"#80334455","weight":1000,"fontSize":6,"fontStyle":"italic","opacity":0.25}"""))
        val label = accepted.nodes.single()
        assertTrue((label.content as AdornmentText).style.italic)
        assertEquals(-24f, label.x, 0f)
        assertEquals(24f, label.y, 0f)
        invalid("gap", node(extra = ",\"gap\":33"))
        invalid("x", node(extra = """, "offset":{"x":-25}"""))
        invalid("onClick", node(extra = ",\"onClick\":true"))
        invalid("opacity", node(extra = """, "style":{"opacity":1.001}"""))
        invalid("color", node(extra = """, "style":{"color":"red"}"""))
        invalid("weight", node(extra = """, "style":{"weight":1.2}"""))
        invalid("source", node(text = """[{"source":"content"}]"""))
    }

    @Test fun budgetsApplyBeforePresentationAndAcrossBranches() {
        fun nodes(count: Int) = Array(count) { node(id = "a$it") }
        fun parts(count: Int) = List(count) { "\"x\"" }.joinToString(",", "[", "]")
        assertEquals(12, decode(*nodes(12)).nodes.size)
        assertThrows(ThemeContractException::class.java) { decode(*nodes(13)) }
        assertEquals(33, (decode(node(text = parts(33))).nodes.single().content as AdornmentText).value.size)
        invalid("text", node(text = parts(34)))
        invalid("text", node(text = """[{"source":"aiState","values":{"idle":${parts(33)},"thinking":${parts(33)},"writing":${parts(33)}}}]"""))
        invalid("text", node(text = """[{"source":"aiState","values":{"idle":["${"a".repeat(256)}"],"writing":["x"]}}]"""))
    }

    @Test fun clocksAcceptOnlyKnownFormatsAndRealTimeZones() {
        assertEquals(7, ThemeMessageAdornments.formats.size)
        for (format in ThemeMessageAdornments.formats) {
            val result = decode(node(text = """[{"source":"currentTime","format":"$format","timeZone":"Asia/Shanghai"}]"""))
            assertFalse(result.systemZone)
            assertEquals(if (format == "iso" || format.endsWith("ss")) 1000L else 60_000L, result.tickMillis)
        }
        val fixed = decode(node(text = """[{"source":"messageTime"}]"""))
        assertTrue(fixed.systemZone)
        assertNull(fixed.tickMillis)
        invalid("timeZone", node(text = """[{"source":"messageTime","timeZone":"Mars/Home"}]"""))
        invalid("format", node(text = """[{"source":"sentAt","format":"xyz"}]"""))
        invalid("format", node(text = """[{"source":"roleName","format":"HH:mm"}]"""))
    }

    @Test fun stateMapsAreSideSpecificAndCannotNest() {
        val ai = """[{"source":"aiState","values":{"idle":[{"source":"currentTime","format":"HH:mm:ss"}],"writing":["输入中"]}}]"""
        val user = """[{"source":"userState","values":{"draft":["草稿"]}},{"source":"replyState","values":{"read":["已读"]}}]"""
        val result = decode(node(text = ai), node(id = "u", target = "userAvatar", text = user))
        assertTrue(result.needsAi && result.needsUser && result.needsReply && result.systemZone)
        assertEquals(1000L, result.tickMillis)
        invalid("source", node(target = "userMessage", text = ai))
        invalid("source", node(text = user))
        invalid("typing", node(text = ai.replace("writing", "typing")))
        invalid("source", node(text = """[{"source":"aiState","values":{"idle":$ai}}]"""))
        invalid("values", node(text = """[{"source":"aiState","values":{}}]"""))
    }
}

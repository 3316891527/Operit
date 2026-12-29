package com.ai.assistance.operit.core.tools.packTool.uidsl

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ToolPkgHostContractsTest {
    @Test fun jsonInputDoesNotBecomeDisplayText() {
        val json = Json.parseToJsonElement("""{"a":[null,true,7,0.5,"07"],"b":{"flag":false}}""")
        assertEquals(mapOf("a" to listOf(null, true, 7L, 0.5, "07"), "b" to mapOf("flag" to false)), json.navigationValue())
    }

    @Test fun onlyNewFinalFrameCanDeliverAReceipt() {
        fun frame(id: String, generation: Long) = """{"tree":{"type":"Text"},
            "__composeActions":{"contextId":"$id","generation":$generation,"counter":1},
            "actionResult":{"type":"toolpkg.ui.present","routeId":"r","input":[1,null,true]}}"""
        val current = ToolPkgComposeDslParser.parseRenderResult(frame("one", 2))!!
        val delivered = mutableListOf<Map<String, Any?>>()
        for (raw in listOf(frame("two", 5), frame("one", 1), frame("one", 2), frame("one", 3))) {
            var receipt: Map<String, Any?>? = null
            val next = ToolPkgComposeDslParser.parseFrame(raw) { receipt = it }
            if (next?.canReplace(current) == true) receipt?.let { delivered.add(it) }
        }
        assertEquals(listOf(1, null, true), delivered.single()["input"])
        assertNull(ToolPkgComposeDslParser.parseFrame("""{"actionResult":{"type":"bad"}}""") { fail() })
    }

    @Test fun presentationRejectsMismatchedAndRepeatedResults() {
        val request = ToolPkgPresentation("current")
        val accepted = mutableListOf<Any?>()
        val result = mapOf("type" to "toolpkg.presentation.complete", "requestId" to "current", "value" to null)
        fun send(value: Map<String, Any?>) = request.receive(value, { accepted.add(it) }, { fail() })
        send(result - "value")
        send(result + ("requestId" to "other"))
        send(result + ("type" to "toolpkg.chat.activate"))
        assertTrue(accepted.isEmpty())
        send(result)
        send(result)
        assertEquals(listOf<Any?>(null), accepted)
    }

    @Test fun cancellationAndDisposalRevokeRequest() {
        for (dispose in listOf(true, false)) {
            val request = ToolPkgPresentation("r")
            val cancel = mapOf("type" to "toolpkg.presentation.cancel", "requestId" to "r")
            var count = 0
            if (dispose) request.close()
            repeat(2) { request.receive(cancel, { fail() }, { count++ }) }
            assertEquals(if (dispose) 0 else 1, count)
            request.receive(cancel + mapOf("type" to "toolpkg.presentation.complete", "value" to 1), { fail() }, { fail() })
        }
    }

    @Test fun textDoesNotGrantAccessToAPluginSuppliedPath() {
        val good = mapOf("type" to "text", "name" to "片段.txt", "content" to "记录", "mediaType" to "text/plain")
        assertEquals(ToolPkgTextAttachment("片段.txt", "记录"), ToolPkgTextAttachment.parse(good))
        for (name in listOf("", "  ", ".", "..", "../x", "x\\y", "x\u0000y")) {
            assertNull(ToolPkgTextAttachment.parse(good + ("name" to name)))
        }
        assertNull(ToolPkgTextAttachment.parse(good + ("mediaType" to "text/html")))
        assertNull(ToolPkgTextAttachment.parse(good + ("filePath" to "/tmp/x")))
        assertNull(ToolPkgTextAttachment.parse(mapOf("type" to "file", "attachment" to mapOf("filePath" to "/tmp/x"))))
    }

    @Test fun workspaceTabConsumesOnlyHostFields() {
        val args = mapOf("workspaceTabId" to "review", "workspaceTabTitle" to "变更", "files" to listOf(1, 2))
        val tab = ToolPkgTabRequest.parse(args)!!
        assertEquals("review", tab.id)
        assertEquals("变更", tab.title)
        assertEquals(mapOf("files" to listOf(1, 2)), tab.input)
        assertEquals(3, args.size)
        assertNull(ToolPkgTabRequest.parse(args + ("workspaceTabId" to " ")))
        assertNull(ToolPkgTabRequest.parse(args + ("workspaceTabTitle" to false)))
    }

    @Test fun fileCandidatesRespectFullSuffixAndInclusiveLimit() {
        val params = mapOf("extensions" to listOf("pdf", "tar.gz"), "maxBytes" to 16L)
        assertTrue(acceptsWorkspaceFile(params, "A.PDF", 16L))
        assertTrue(acceptsWorkspaceFile(params, "A.TAR.gz", 0L))
        assertFalse(acceptsWorkspaceFile(params, "A.PDF", 17L))
        assertFalse(acceptsWorkspaceFile(params, "A.PDF", null))
        assertFalse(acceptsWorkspaceFile(params, "APDF", 1L))
        assertFalse(acceptsWorkspaceFile(params, "a.pdf.exe", 1L))
        assertFalse(acceptsWorkspaceFile(params, "A.gz", 1L))
        assertTrue(acceptsWorkspaceFile(params - "maxBytes", "A.PDF", null))
        for (invalid in listOf(-1L, "16", 16.0, true)) {
            assertFalse(acceptsWorkspaceFile(params + ("maxBytes" to invalid), "A.PDF", 1L))
        }
    }
}

package com.ai.assistance.operit.api.chat.protocol.gemini.content

import com.ai.assistance.operit.api.chat.model.probeGeminiEcho
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.core.chat.protocol.ChatMarkupRegex
import com.ai.assistance.operit.core.chat.protocol.MessageSectionCodec
import com.ai.assistance.operit.core.chat.protocol.ToolCallMarkup
import com.ai.assistance.operit.core.chat.protocol.protocolMetaDisplayText
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GeminiToolReplayTest {
    private fun call(tag: String, signature: String? = null): String = buildString {
        append("""<$tag name="echo"><param name="text">ping</param></$tag>""")
        if (signature != null) appendGeminiThoughtSignatureMeta(this, signature, tag)
    }
    private fun signatures(content: String): List<String?> {
        val restored = MessageSectionCodec.render(MessageSectionCodec.parse(content))
        return geminiCallSignatures(restored, ToolCallMarkup.findCalls(restored))
    }

    @Test fun `sparse calls keep their own signatures even for identical names`() {
        val content = call("tool_a", "first") + call("tool_b") + call("tool_c", "last")
        assertEquals(listOf("first", null, "last"), signatures(content))
        assertFalse(protocolMetaDisplayText(content).contains("thought_signature"))
        assertFalse(ChatMarkupRegex.removeGeminiThoughtSignatureMeta(content).contains("<meta"))
    }

    @Test fun `legacy trailing parallel signature belongs only to first call`() {
        val tail = ChatMarkupRegex.geminiThoughtSignatureMetaTag(encodeGeminiThoughtSignature("old"))
        val group = call("tool_a") + call("tool_b")
        assertEquals(listOf("old", null), signatures(group + tail))
        assertEquals(listOf("old", "old"), signatures(group + tail + tail))
    }

    @Test fun `unrelated signature is not reassigned to edited tool`() {
        assertEquals(listOf<String?>(null), signatures(call("tool_a", "x").replace("call=\"tool_a\"", "call=\"tool_b\"")))
    }

    @Test fun `recognizes both field spellings and does not turn JSON null into a signature`() {
        val p = JSONObject().put("thoughtSignature", JSONObject.NULL)
        assertNull(p.optGeminiThoughtSignature())
        assertEquals("abc+/=", p.put("thought_signature", "abc+/=").optGeminiThoughtSignature())
        assertEquals("second", p.put("thoughtSignature", "second").optGeminiThoughtSignature())
    }

    @Test fun `probe replays real reply before sending local result`() = runBlocking {
        val requests = mutableListOf<List<PromptTurn>>()
        val response = call("tool_abc", "from-model")
        val ok = probeGeminiEcho { history ->
            requests.add(history)
            if (requests.size == 1) response else "ping"
        }
        assertTrue(ok)
        assertEquals(2, requests.size)
        assertEquals(PromptTurnKind.USER, requests.first().single().kind)
        assertEquals(response, requests.last()[1].content)
        assertEquals(PromptTurnKind.TOOL_RESULT, requests.last().last().kind)
    }

    @Test fun `probe cannot pass on empty acknowledgement or another call`() = runBlocking {
        for (answer in listOf("", "wrong", call("tool_b"))) {
            assertFalse(probeGeminiEcho { if (it.size == 1) call("tool_a") else answer })
        }
    }

    @Test fun `probe never answers unrelated calls or plain text`() = runBlocking {
        for (bad in listOf("ping", call("tool_a").replace("echo", "other"), call("tool_a") + call("tool_b"))) {
            var count = 0
            assertFalse(probeGeminiEcho { count++; bad })
            assertEquals(1, count)
        }
    }
}

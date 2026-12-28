package com.ai.assistance.operit.core.tools.permissions

import com.ai.assistance.operit.core.tools.protocol.AITool
import com.ai.assistance.operit.core.tools.protocol.ToolParameter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ChatToolApprovalsTest {
    @Test fun exactRequestOnly() = runBlocking {
        val broker = ChatToolApprovals()
        val tool = AITool("read", listOf(ToolParameter("__operit_hidden", "secret")))
        val reply = CompletableDeferred<ToolPermissionCheckResult>()
        val id = broker.open("a", tool, "read", reply)
        assertFalse(broker.requests.value.toString().contains("secret"))
        assertTrue(runCatching { broker.respond("p", "b", id, "allow") }.isFailure)
        assertTrue(runCatching { broker.respond("p", "a", "old", "allow") }.isFailure)
        assertFalse(reply.isCompleted)
        broker.respond("p", "a", id, "allow_session")
        assertTrue(reply.await().isGranted)
        assertTrue(broker.requests.value.isEmpty())
        assertTrue(runCatching { broker.respond("p", "a", id, "deny") }.isFailure)
        assertTrue(broker.permitted("a", tool))
        assertFalse(broker.permitted("b", tool))
        broker.forget("p")
        assertFalse(broker.permitted("a", tool))
    }
}

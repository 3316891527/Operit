package com.ai.assistance.operit.core.tools.mcp

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class McpStartBatchTest {
    @Test fun concurrentWaitersShareOneResult() = runBlocking {
        val batch = McpStartBatch<Int>(this)
        val gate = CompletableDeferred<Unit>()
        val first = batch.start { gate.await(); it.complete(7) }
        assertSame(first, batch.start { error("不应重复启动") })
        assertNull(withTimeoutOrNull(5) { first.await() })
        assertTrue(first.isActive)
        gate.complete(Unit)
        assertEquals(7, first.await())
        assertEquals(8, batch.start { it.complete(8) }.await())
    }

    @Test fun missingCallbackDoesNotHang() = runBlocking {
        val batch = McpStartBatch<Int>(this)
        val error = runCatching { batch.start { }.await() }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
    }
}

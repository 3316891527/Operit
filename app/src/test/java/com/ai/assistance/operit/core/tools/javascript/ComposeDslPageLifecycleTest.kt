package com.ai.assistance.operit.core.tools.javascript

import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiContract
import com.ai.assistance.operit.core.tools.packTool.metadata.ToolPkgApiVersion
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslActionSnapshot
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslNode
import com.ai.assistance.operit.core.tools.packTool.uidsl.ToolPkgComposeDslRenderResult
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeDslPageLifecycleTest {
    @Test
    fun onlyKnownV2ContractsEnablePageNotifications() {
        for (version in listOf(null, "1.0.0", "1.0.1", "1.1.0", "2.0.2", "2.1.0", "3.0.0")) {
            val page = ComposeDslPageLifecycle()
            assertFalse(page.mount(version?.let { ToolPkgApiVersion.parse(it) }))
            page.requestFrame("not-mounted")
            assertTrue(page.frames.tryReceive().isFailure)
            page.close()
        }
        val neverMounted = ComposeDslPageLifecycle()
        neverMounted.close()
        assertTrue(neverMounted.frames.tryReceive().isClosed)
        for (contract in listOf(ToolPkgApiContract.V200, ToolPkgApiContract.V201)) {
            val page = ComposeDslPageLifecycle()
            assertTrue(page.mount(contract.version))
            page.requestFrame("first")
            page.requestFrame("later")
            page.requestFrame(" ")
            assertEquals("later", page.frames.tryReceive().getOrThrow())
            assertTrue(page.frames.tryReceive().isFailure)
            page.close()
        }
    }

    @Test
    fun closedPageDropsQueuedAndLateFramesWithoutAffectingReplacement() {
        val first = ComposeDslPageLifecycle()
        val second = ComposeDslPageLifecycle()
        first.mount(ToolPkgApiContract.V201.version)
        second.mount(ToolPkgApiContract.V201.version)
        first.requestFrame("old")
        first.close()
        first.requestFrame("late")
        assertFalse(first.mount(ToolPkgApiContract.V201.version))
        assertTrue(first.frames.tryReceive().isClosed)
        second.requestFrame("new")
        assertEquals("new", second.frames.tryReceive().getOrThrow())
        second.close()
    }

    @Test
    fun onlyANewerFrameOfTheCurrentInstanceCanReplaceTheTree() {
        fun frame(id: String, revision: Long) = ToolPkgComposeDslRenderResult(
            ToolPkgComposeDslNode("Text", emptyMap(), emptyList()), emptyMap(), emptyMap(),
            ToolPkgComposeDslActionSnapshot(id, revision, 0L)
        )
        val current = frame("page", 3)
        assertFalse(frame("old", 10).canReplace(current))
        assertFalse(frame("page", 2).canReplace(current))
        assertFalse(current.canReplace(current))
        assertFalse(current.canReplace(null))
        assertFalse(current.copy(actionSnapshot = null).canReplace(current))
        assertTrue(frame("page", 4).canReplace(current))
    }

    @Test
    fun onlyTheLastReleaseSchedulesOneCleanupBeforeDestroy() {
        val page = ComposeDslPageLifecycle()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val order = mutableListOf<String>()
        val done = CountDownLatch(1)
        try {
            fun release() = page.release(scope, { order.add("cleanup") }, {
                page.close()
                order.add("destroy")
                done.countDown()
            })
            assertFalse(release())
            page.mount(ToolPkgApiContract.V200.version)
            assertTrue(release())
            assertFalse(release())
            assertTrue(done.await(5, TimeUnit.SECONDS))
            assertEquals(listOf("cleanup", "destroy"), order)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun hungCleanupCannotBlockTheIndependentShutdownTask() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val blocked = CountDownLatch(1)
        val destroyed = CountDownLatch(1)
        val calls = AtomicInteger()
        val page = ComposeDslPageLifecycle()
        page.mount(ToolPkgApiContract.V201.version)
        try {
            assertTrue(page.release(scope, { blocked.await() }, {
                calls.incrementAndGet()
                page.close()
                destroyed.countDown()
            }, timeoutMillis = 50))
            assertTrue(destroyed.await(5, TimeUnit.SECONDS))
            assertEquals(1, calls.get())
        } finally {
            blocked.countDown()
            scope.cancel()
        }
    }
}

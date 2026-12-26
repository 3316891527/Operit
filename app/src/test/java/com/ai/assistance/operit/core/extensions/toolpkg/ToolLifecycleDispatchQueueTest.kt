package com.ai.assistance.operit.core.extensions.toolpkg

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test

class ToolLifecycleDispatchQueueTest {
    private class Paused : CoroutineDispatcher() {
        private val work = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { work.addLast(block) }
        fun drain() { while (work.isNotEmpty()) work.removeFirst().run() }
    }

    @Test fun saturationPreservesAcceptedOrderAndConsumerKeepsRunningAfterPayloadFailure() {
        val dispatcher = Paused()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val received = mutableListOf<Int>()
        val failed = mutableListOf<Int>()
        val queue = ToolLifecycleDispatchQueue<Int>(scope, 3, { id ->
            if (id == 1) error("载荷异常")
            if (id == 2) throw CancellationException("订阅者取消")
            received += id
        }, { id, _ -> failed += id })
        try {
            repeat(3) { assertTrue(queue.offer(it)) }
            repeat(40) { assertFalse(queue.offer(100 + it)) }
            dispatcher.drain()
            assertTrue(queue.offer(3))
            dispatcher.drain()
            assertEquals(listOf(0, 3), received)
            assertEquals(listOf(1, 2), failed)
        } finally { scope.cancel(); dispatcher.drain() }
        assertFalse(queue.offer(4))
    }

    @Test fun cancellingBeforeFirstDeliveryReleasesPendingWork() {
        val dispatcher = Paused()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val received = mutableListOf<String>()
        val queue = ToolLifecycleDispatchQueue<String>(scope, 8, { received += it }, { _, e -> throw e })
        assertTrue(queue.offer("queued"))
        scope.cancel()
        dispatcher.drain()
        assertTrue(received.isEmpty())
        assertFalse(queue.offer("later"))
    }
}

package com.ai.assistance.operit.core.theme.studio

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class StudioCaptureQueueTest {
    private val discarded = mutableListOf<Int>()
    private val queue = StudioCaptureQueue<String, Int> { discarded.add(it) }
    private val host = Any()

    private suspend fun failure(block: suspend () -> Unit): String {
        try { block() } catch (e: StudioFailure) { return e.code }
        error("Expected a rejection")
    }

    @Test fun requiresLiveHostAndFreshVersion() = runBlocking {
        assertEquals("PREVIEW_HOST_UNAVAILABLE", failure { queue.capture("v1", 1000) { true } })
        queue.attach(host)
        assertEquals("PREVIEW_STALE", failure { queue.capture("v1", 1000) { false } })
        assertNull(queue.pending.value)
    }

    @Test fun stopsAtRevisionBarrierAfterDraw() = runBlocking {
        queue.attach(host)
        var version = "v1"
        val task = async { failure { queue.capture("v1", 2000) { version == "v1" } } }
        val request = queue.pending.filterNotNull().first()
        version = "v2"; queue.complete(request, 1)
        assertEquals("PREVIEW_STALE", task.await()); assertEquals(listOf(1), discarded)
    }

    @Test fun recreationCannotCompletePreviousView() = runBlocking {
        queue.attach(host)
        val task = async { failure { queue.capture("v1", 2000) { true } } }
        val old = queue.pending.filterNotNull().first()
        queue.attach(Any()); queue.detach(host)
        assertEquals("PREVIEW_HOST_UNAVAILABLE", task.await()); assertTrue(queue.available)
        val next = async { queue.capture("v2", 2000) { true } }
        val fresh = queue.pending.filterNotNull().first()
        queue.complete(old, 1); queue.complete(fresh, 2); queue.complete(fresh, 3)
        assertEquals(2, next.await()); assertEquals(listOf(1, 3), discarded)
    }

    @Test fun cancellationAndTimeoutNeverPublish() = runBlocking {
        queue.attach(host)
        val task = async { queue.capture("v1", 2000) { true } }
        val old = queue.pending.filterNotNull().first()
        task.cancelAndJoin(); queue.complete(old, 3)
        assertEquals(listOf(3), discarded); assertNull(queue.pending.value)
        assertEquals("PREVIEW_TIMEOUT", failure { queue.capture("v2", 30) { true } })
        assertNull(queue.pending.value)
    }
}

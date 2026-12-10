package com.ai.assistance.operit.core.chat.runtime

import com.ai.assistance.operit.util.stream.MutableSharedStreamImpl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolResponseStartTest {
    @Test
    fun completedStreamIsDeliveredToItsOwnRequestEvenWhenAlreadyClearedFromService() = runBlocking {
        val first = ToolResponseStart()
        val second = ToolResponseStart()
        val stream = MutableSharedStreamImpl<String>(replay = 1)
        assertTrue(first.bind("chat", 7))
        assertFalse(first.bind("chat", 8))
        first.publish("chat", 8, MutableSharedStreamImpl())
        first.publish("chat", 7, stream)
        stream.tryEmit("done")
        stream.close()
        first.fail("迟到的错误")
        val other = async(start = CoroutineStart.UNDISPATCHED) { second.await() }
        assertFalse(other.isCompleted)
        val result = first.await()
        assertEquals(ToolResponseOwner("chat", 7), result.owner)
        assertSame(stream, result.stream)
        assertEquals(listOf("done"), result.stream.replayCache)
        other.cancelAndJoin()
    }

    @Test
    fun firstFailureBelongsToTheRequestAndPreventsBinding() {
        val start = ToolResponseStart()
        start.fail("invalid configuration")
        assertFalse(start.bind("other", 1))
        start.publish("other", 1, MutableSharedStreamImpl())
        val error = assertThrows(IllegalStateException::class.java) { runBlocking { start.await() } }
        assertEquals("invalid configuration", error.message)
    }

    @Test
    fun abandonedBeforeBindingCancelsPreparationAndRejectsLateJobs() {
        val start = ToolResponseStart()
        val preparation = Job()
        val summary = Job()
        start.trackPreparation(preparation)
        start.trackPreparation(summary)
        assertNull(start.abandon())
        assertTrue(preparation.isCancelled)
        assertTrue(summary.isCancelled)
        assertFalse(start.bind("chat", 7))
        val late = Job()
        start.trackPreparation(late)
        assertTrue(late.isCancelled)
        assertThrows(CancellationException::class.java) { runBlocking { start.await() } }
    }

    @Test
    fun abandonedAfterBindingReturnsOnlyTheActiveTurnToCancel() {
        val start = ToolResponseStart()
        val preparation = Job()
        start.trackPreparation(preparation)
        assertTrue(start.bind("chat", 7))
        assertEquals(ToolResponseOwner("chat", 7), start.abandon())
        assertFalse(preparation.isCancelled)
        preparation.complete()
        start.publish("chat", 7, MutableSharedStreamImpl())
        assertThrows(CancellationException::class.java) { runBlocking { start.await() } }
    }

    @Test
    fun cancelledPreparationWakesTheWaiterBeforeAStreamExists() {
        val start = ToolResponseStart()
        val preparation = Job()
        start.trackPreparation(preparation)
        preparation.cancel(CancellationException("configuration cancelled"))
        val error = assertThrows(IllegalStateException::class.java) { runBlocking { start.await() } }
        assertEquals("configuration cancelled", error.message)
    }
}

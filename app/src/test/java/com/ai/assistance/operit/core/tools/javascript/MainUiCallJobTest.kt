package com.ai.assistance.operit.core.tools.javascript

import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainUiCallJobTest {
    @Test fun endedScriptAndCancelledCallerNeverStartQueuedInput() {
        for (mode in listOf("before", "queued", "failure", "caller", "timeout")) {
            val end = CompletableFuture<Unit>()
            val caller = Job()
            if (mode == "before") end.complete(Unit)
            val owner = mainUiCallJob(caller, end)
            when (mode) {
                "queued" -> end.complete(Unit)
                "failure" -> end.completeExceptionally(IllegalStateException())
                "caller" -> caller.cancel()
                "timeout" -> end.cancel(false)
            }
            var started = false
            val failure = runCatching { runBlocking(Dispatchers.IO + owner) { started = true } }.exceptionOrNull()
            assertTrue(mode, failure is CancellationException)
            assertFalse(mode, started)
            assertTrue(mode, owner.isCancelled)
            if (mode != "caller") assertTrue(caller.isActive)
            caller.cancel()
        }
    }

    @Test fun endingOneScriptStopsItsWorkerButNotTheSiblingCall() = runBlocking {
        val caller = Job()
        val end = CompletableFuture<Unit>()
        val otherEnd = CompletableFuture<Unit>()
        val owner = mainUiCallJob(caller, end)
        val sibling = mainUiCallJob(caller, otherEnd)
        val ready = CompletableDeferred<Unit>()
        val worker = async(Dispatchers.IO) {
            runCatching {
                runBlocking(Dispatchers.IO + owner) {
                    ready.complete(Unit)
                    awaitCancellation()
                }
            }.exceptionOrNull()
        }
        try {
            withTimeout(5000) {
                ready.await()
                end.complete(Unit)
                assertTrue(worker.await() is CancellationException)
            }
            assertTrue(sibling.isActive)
            assertTrue(caller.isActive)
        } finally {
            caller.cancel()
            otherEnd.complete(Unit)
        }
    }
}

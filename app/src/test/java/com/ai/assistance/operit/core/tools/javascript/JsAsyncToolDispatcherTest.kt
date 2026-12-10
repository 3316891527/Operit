package com.ai.assistance.operit.core.tools.javascript

import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class JsAsyncToolDispatcherTest {
    @Test(timeout = 8_000)
    fun inFlightLimitIncludesUndeliveredResultsAcrossEngines() = runBlocking {
        val dispatcher = JsAsyncToolDispatcher(2)
        val first = CoroutineScope(SupervisorJob())
        val second = CoroutineScope(SupervisorJob())
        val deliveries = List(2) { Job() }
        val ready = CountDownLatch(2)
        try {
            val tasks = listOf(first, second).mapIndexed { index, scope ->
                dispatcher.dispatch(scope) { ready.countDown(); deliveries[index] }
            }
            assertTrue(ready.await(3, TimeUnit.SECONDS))
            repeat(32) {
                assertThrows(RejectedExecutionException::class.java) {
                    dispatcher.dispatch(first) { error("拒绝的调用不能进入执行器") }
                }
            }
            deliveries[0].complete()
            tasks[0].join()
            val ran = AtomicBoolean()
            dispatcher.dispatch(second) { ran.set(true); null }.join()
            assertTrue(ran.get())
            assertFalse(tasks[1].isCompleted)
            deliveries[1].complete()
            tasks.joinAll()
        } finally {
            deliveries.forEach { it.cancel() }
            first.cancel()
            second.cancel()
        }
    }

    @Test(timeout = 8_000)
    fun defaultCapacityAccommodatesExistingDownloadBatch() = runBlocking {
        val dispatcher = JsAsyncToolDispatcher()
        val delivery = Job()
        try {
            // 下载契约用例会在同一批次发出 27 个调用。
            val tasks = List(27) { dispatcher.dispatch(this) { delivery } }
            delivery.complete()
            tasks.joinAll()
        } finally {
            delivery.cancel()
        }
    }

    @Test(timeout = 8_000)
    fun closingEngineInterruptsBlockedCallAndReleasesSlot() = runBlocking {
        val dispatcher = JsAsyncToolDispatcher(1)
        val engine = CoroutineScope(SupervisorJob())
        val ready = CountDownLatch(1)
        val blocked = CountDownLatch(1)
        val interrupted = AtomicBoolean()
        try {
            val call = dispatcher.dispatch(engine) {
                ready.countDown()
                try { blocked.await() } catch (e: InterruptedException) { interrupted.set(true); throw e }
                null
            }
            assertTrue(ready.await(3, TimeUnit.SECONDS))
            engine.cancel()
            call.join()
            assertTrue(interrupted.get())
            dispatcher.dispatch(this) { null }.join()
        } finally {
            blocked.countDown()
            engine.cancel()
        }
    }

    @Test(timeout = 8_000)
    fun closedEngineAndToolFailureBothReleaseAdmission() = runBlocking {
        val dispatcher = JsAsyncToolDispatcher(1)
        val reported = CompletableDeferred<Throwable>()
        val engine = CoroutineScope(SupervisorJob() + CoroutineExceptionHandler { _, error -> reported.complete(error) })
        try {
            val failure = IllegalStateException("测试错误")
            dispatcher.dispatch(engine) { throw failure }.join()
            // 协程恢复堆栈时会复制异常，并通过 cause 保留原始实例。
            assertTrue(generateSequence(reported.await(), Throwable::cause).any { it === failure })
            engine.cancel()
            val ran = AtomicBoolean()
            dispatcher.dispatch(engine) { ran.set(true); null }.join()
            assertFalse(ran.get())
            dispatcher.dispatch(this) { null }.join()
        } finally {
            engine.cancel()
        }
    }
}

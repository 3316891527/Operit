package com.ai.assistance.operit.core.diagnostics

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalExceptionHandlerTest {
    @Test
    fun reportFailureStillTerminates() {
        val secondary = OutOfMemoryError("测试报告阶段故障")
        var terminations = 0
        val handler = GlobalExceptionHandler({ throw secondary }, { terminations++ })
        val error = assertThrows(OutOfMemoryError::class.java) {
            handler.uncaughtException(Thread.currentThread(), IllegalStateException())
        }
        assertSame(secondary, error)
        assertEquals(1, terminations)
    }

    @Test(timeout = 8_000)
    fun concurrentFailuresProduceOneReportAndOneExit() {
        val entered = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val reports = AtomicInteger()
        val exits = AtomicInteger()
        val handler = GlobalExceptionHandler({
            reports.incrementAndGet()
            entered.countDown()
            finish.await()
        }, { exits.incrementAndGet() })
        val failure = IllegalStateException()
        val owner = thread { handler.uncaughtException(Thread.currentThread(), failure) }
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS))
            handler.uncaughtException(Thread.currentThread(), failure)
            assertEquals(1, reports.get())
            assertEquals(0, exits.get())
        } finally {
            finish.countDown()
            owner.join()
        }
        assertEquals(1, exits.get())
    }
}

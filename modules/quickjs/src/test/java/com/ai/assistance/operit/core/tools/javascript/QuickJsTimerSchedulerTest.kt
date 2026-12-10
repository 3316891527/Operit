package com.ai.assistance.operit.core.tools.javascript

import java.util.ArrayDeque
import java.util.concurrent.Delayed
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickJsTimerSchedulerTest {
    private class Alarm(val tick: Runnable) : FutureTask<Unit>(tick, Unit), ScheduledFuture<Unit> {
        override fun getDelay(unit: TimeUnit): Long = 0
        override fun compareTo(other: Delayed): Int = 0
    }

    private class Clock : ScheduledThreadPoolExecutor(1) {
        val alarms = mutableListOf<Alarm>()
        var delayMs = -1L
        var periodMs = -1L

        override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> {
            delayMs = unit.toMillis(delay)
            return Alarm(command).also(alarms::add)
        }

        override fun scheduleAtFixedRate(command: Runnable, first: Long, period: Long, unit: TimeUnit): ScheduledFuture<*> {
            periodMs = unit.toMillis(period)
            return schedule(command, first, unit)
        }
    }

    private class RuntimeQueue : Executor {
        val work = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { work.addLast(command) }
        fun next() = work.removeFirst().run()
    }

    @Test
    fun `each interval occupies one position until callback and synchronous work finish`() {
        val clock = Clock()
        val queue = RuntimeQueue()
        val calls = mutableListOf<Int>()
        QuickJsTimerScheduler(queue, { id ->
            calls += id
            // 在回调内部通知到期，模拟脚本运行期间时钟继续前进。
            repeat(20) { clock.alarms.first().tick.run() }
        }, clock).use { scheduler ->
            scheduler.schedule(1, 0, true)
            assertEquals(1L, clock.periodMs)
            assertEquals(1L, clock.delayMs)
            scheduler.schedule(2, 30, true)
            repeat(1_000) { clock.alarms.first().tick.run() }
            clock.alarms.last().tick.run()
            assertEquals(2, queue.work.size)
            queue.next()
            assertEquals(1, queue.work.size)
            queue.next()
            // 第一个周期已经结束，第二个定时器运行时可重新登记第一项的通知。
            assertEquals(1, queue.work.size)
            queue.next()
            assertEquals(listOf(1, 2, 1), calls)
            assertTrue(queue.work.isEmpty())
        }
    }

    @Test
    fun `cancel and reuse of the same id discard queued and late notifications`() {
        val clock = Clock()
        val queue = RuntimeQueue()
        val calls = mutableListOf<Int>()
        QuickJsTimerScheduler(queue, calls::add, clock).use { scheduler ->
            scheduler.schedule(7, 1, true)
            val old = clock.alarms.single()
            old.tick.run()
            scheduler.cancel(7)
            scheduler.schedule(7, 1, false)
            old.tick.run()
            clock.alarms.last().tick.run()
            assertEquals(2, queue.work.size)
            queue.next()
            assertTrue(calls.isEmpty())
            queue.next()
            assertEquals(listOf(7), calls)
            assertTrue(old.isCancelled)
        }
    }

    @Test
    fun `zero delay timeout delivers once and releases its registration before the callback`() {
        val clock = Clock()
        val queue = RuntimeQueue()
        val calls = mutableListOf<Int>()
        lateinit var scheduler: QuickJsTimerScheduler
        scheduler = QuickJsTimerScheduler(queue, { id ->
            calls += id
            scheduler.cancel(id)
        }, clock)
        scheduler.use {
            scheduler.schedule(3, -1, false)
            assertEquals(0L, clock.delayMs)
            val alarm = clock.alarms.single()
            alarm.tick.run()
            alarm.tick.run()
            queue.next()
            alarm.tick.run()
            assertTrue(queue.work.isEmpty())
            assertEquals(listOf(3), calls)
            // 回调内的 cancel 不应找到已经消费的单次定时器。
            assertTrue(!alarm.isCancelled)
        }
    }

    @Test
    fun `closing with queued work prevents delivery and stops the clock`() {
        val clock = Clock()
        val queue = RuntimeQueue()
        val calls = mutableListOf<Int>()
        val scheduler = QuickJsTimerScheduler(queue, calls::add, clock)
        scheduler.schedule(1, 20, false)
        scheduler.schedule(2, 999, true)
        clock.alarms.forEach { it.tick.run() }
        scheduler.close()
        clock.alarms.forEach { it.tick.run() }
        assertEquals(2, queue.work.size)
        repeat(2) { queue.next() }
        assertTrue(calls.isEmpty())
        assertTrue(clock.isShutdown)
        assertTrue(clock.alarms.all { it.isCancelled })
    }

    @Test
    fun `throwing callback releases its interval and rejecting executor cancels its registration`() {
        val clock = Clock()
        val queue = RuntimeQueue()
        val failure = IllegalStateException("callback")
        QuickJsTimerScheduler(queue, { throw failure }, clock).use { scheduler ->
            scheduler.schedule(4, 10, true)
            repeat(2) {
                clock.alarms.single().tick.run()
                assertSame(failure, assertThrows(IllegalStateException::class.java) { queue.next() })
            }
        }
        val otherClock = Clock()
        val rejected = RejectedExecutionException()
        QuickJsTimerScheduler(Executor { throw rejected }, { error("unexpected dispatch") }, otherClock).use { scheduler ->
            scheduler.schedule(8, 10, true)
            val alarm = otherClock.alarms.single()
            assertSame(rejected, assertThrows(RejectedExecutionException::class.java) { alarm.tick.run() })
            alarm.tick.run()
            assertTrue(alarm.isCancelled)
        }
    }
}

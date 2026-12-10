package com.ai.assistance.operit.core.tools.javascript

import java.io.Closeable
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class QuickJsTimerScheduler(
    private val runtimeExecutor: Executor,
    private val dispatchTimer: (Int) -> Unit,
    private val clock: ScheduledExecutorService = ScheduledThreadPoolExecutor(1) { work ->
        Thread(work, "QuickJsNativeTimer").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true },
) : Closeable {
    private class Timer(val id: Int, val repeat: Boolean) {
        lateinit var alarm: ScheduledFuture<*>
        var pending = false
    }

    private val timers = mutableMapOf<Int, Timer>()
    private val lock = Any()

    fun schedule(id: Int, delayMs: Long, repeat: Boolean) {
        synchronized(lock) {
            timers.remove(id)?.alarm?.cancel(false)
            val timer = Timer(id, repeat)
            val tick = Runnable { enqueue(timer) }
            val delay = delayMs.coerceAtLeast(if (repeat) 1L else 0L)
            // 零延时任务也须等登记完成，避免完成后又把旧任务写回表中。
            timer.alarm = if (repeat) {
                clock.scheduleAtFixedRate(tick, delay, delay, TimeUnit.MILLISECONDS)
            } else {
                clock.schedule(tick, delay, TimeUnit.MILLISECONDS)
            }
            timers[id] = timer
        }
    }

    private fun enqueue(timer: Timer) {
        synchronized(lock) {
            if (timers[timer.id] !== timer || timer.pending) return
            // 保留登记直到同步回调和首批 Promise 作业完成，慢回调期间同一周期只占一个位置。
            timer.pending = true
        }
        try {
            runtimeExecutor.execute { deliver(timer) }
        } catch (error: RejectedExecutionException) {
            synchronized(lock) {
                if (!timers.remove(timer.id, timer)) return
                timer.alarm.cancel(false)
            }
            throw error
        }
    }

    private fun deliver(timer: Timer) {
        synchronized(lock) {
            // 取消或替换后，已投递到运行线程的旧任务也不能触发新登记。
            if (timers[timer.id] !== timer) return
            if (!timer.repeat) timers.remove(timer.id)
        }
        try {
            dispatchTimer(timer.id)
        } finally {
            if (timer.repeat) synchronized(lock) { timer.pending = false }
        }
    }

    fun cancel(id: Int) {
        synchronized(lock) { timers.remove(id)?.alarm?.cancel(false) }
    }

    override fun close() {
        synchronized(lock) {
            for (timer in timers.values) timer.alarm.cancel(false)
            timers.clear()
            clock.shutdownNow()
        }
    }
}

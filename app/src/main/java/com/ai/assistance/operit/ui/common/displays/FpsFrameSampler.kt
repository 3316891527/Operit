package com.ai.assistance.operit.ui.common.displays

/** 只统计主线程帧回调，不将回调个数冒充屏幕呈现的新画面数。 */
internal class FpsFrameSampler(private val intervalNanos: Long = NANOS_PER_SECOND) {
    private var windowStartNanos = Long.MIN_VALUE
    private var frameCount = 0

    fun recordFrame(frameTimeNanos: Long): Int? {
        if (windowStartNanos == Long.MIN_VALUE) {
            windowStartNanos = frameTimeNanos
            return null
        }
        frameCount++
        val elapsedNanos = frameTimeNanos - windowStartNanos
        if (elapsedNanos < intervalNanos) return null
        val fps = (frameCount * NANOS_PER_SECOND / elapsedNanos).toInt()
        frameCount = 0
        windowStartNanos = frameTimeNanos
        return fps
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000L
    }
}

internal enum class FrameBand { NORMAL, SLOW, CRITICAL, UNKNOWN }

internal fun frameBand(fps: Int, refreshHz: Float): FrameBand = when {
    !refreshHz.isFinite() || refreshHz <= 0f -> FrameBand.UNKNOWN
    fps >= refreshHz * 0.9f -> FrameBand.NORMAL
    fps >= refreshHz * 0.7f -> FrameBand.SLOW
    else -> FrameBand.CRITICAL
}

internal data class WindowFrameStats(val p95Nanos: Long, val late: Int, val measured: Int)

/** 渲染耗时和主线程帧回调是两套数据。固定大小的缓冲只在发布时排序，不为每帧分配对象。 */
internal class WindowFrameSamples {
    private val durations = LongArray(256)
    private var count = 0
    private var late = 0

    @Synchronized
    fun record(durationNanos: Long, budgetNanos: Long) {
        if (durationNanos <= 0L || budgetNanos <= 0L || count == durations.size) return
        durations[count++] = durationNanos
        if (durationNanos > budgetNanos) late++
    }

    @Synchronized
    fun take(): WindowFrameStats? {
        if (count == 0) return null
        durations.sort(0, count)
        // 最近秩法：第 ceil(0.95 * n) 个样本，数组从零开始。
        val result = WindowFrameStats(durations[count - 1 - count / 20], late, count)
        count = 0
        late = 0
        return result
    }
}

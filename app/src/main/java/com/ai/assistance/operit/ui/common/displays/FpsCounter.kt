package com.ai.assistance.operit.ui.common.displays

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.View
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.LifecycleStartEffect
import com.ai.assistance.operit.data.preferences.DisplayPreferencesManager

private val LocalFrameCounter = compositionLocalOf<FpsCounter?> { null }

/** 各个 Activity 共用显示偏好，但采样和显示层只跟随各自的窗口及生命周期。 */
@Composable
internal fun FrameCounterHost(window: Window, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFrameCounter provides rememberFrameCounter(window), content = content)
}

/** 一个主窗口只创建一条采样链。界面切换不会重置读数；停用或退到后台时释放所有帧监听。 */
@Composable
private fun rememberFrameCounter(window: Window): FpsCounter? {
    val preferences = remember(window) { DisplayPreferencesManager.getInstance(window.context) }
    val enabled by preferences.showFpsCounter.collectAsState(initial = false)
    if (!enabled) return null
    val detailed by preferences.showFrameTimings.collectAsState(initial = false)
    val counter = remember(window, detailed) { FpsCounter(window, detailed) }
    LifecycleStartEffect(counter) {
        counter.start()
        onStopOrDispose { counter.stop() }
    }
    return counter
}

/** 全屏对话框使用不同的 Android 窗口，临时接管显示层和该窗口的耗时统计。 */
@Composable
internal fun FrameCounterDialogWindow() {
    val counter = LocalFrameCounter.current ?: return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    DisposableEffect(counter, window) {
        val unregister = counter.register(window)
        onDispose { unregister() }
    }
}

private class FpsCounter(root: Window, private val detailed: Boolean) : Choreographer.FrameCallback {
    private val windows = FrameWindowStack(root)
    private val clock = Choreographer.getInstance()
    private var sampler: FpsFrameSampler? = null
    private var timingThread: HandlerThread? = null
    private var target: FrameTarget? = null
    private var lastFps: Int? = null

    fun start() {
        if (sampler != null) return
        sampler = if (detailed) FpsFrameSampler(500_000_000L) else FpsFrameSampler()
        if (detailed) timingThread = HandlerThread("OperitFrameMetrics").apply { start() }
        retarget()
        clock.postFrameCallback(this)
    }

    fun stop() {
        sampler = null
        lastFps = null
        clock.removeFrameCallback(this)
        target?.close()
        target = null
        timingThread?.quitSafely()
        timingThread = null
    }

    fun register(window: Window): () -> Unit {
        val remove = windows.register(window)
        retarget()
        return {
            remove()
            retarget()
        }
    }

    private fun retarget() {
        val current = windows.current
        if (sampler == null || target?.window === current) return
        target?.close()
        target = FrameTarget(current, timingThread?.let { Handler(it.looper) })
        lastFps?.let { target?.publish(it) }
    }

    override fun doFrame(frameTimeNanos: Long) {
        val active = sampler ?: return
        active.recordFrame(frameTimeNanos)?.let {
            lastFps = it
            target?.publish(it)
        }
        clock.postFrameCallback(this)
    }
}

/** 窗口统计与主线程采样分开，旧窗口的迟到通知只会写入它自己的缓冲。 */
private class FrameTarget(val window: Window, private val handler: Handler?) : View.OnAttachStateChangeListener {
    private val decor = window.decorView
    private val badge = FrameRateBadge(decor)
    private val samples = if (handler == null) null else WindowFrameSamples()
    @Volatile private var refreshHz = 0f
    private var observing = false
    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val budget = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            metrics.getMetric(FrameMetrics.DEADLINE)
        } else {
            val hz = refreshHz
            if (hz > 0f) (1e9 / hz).toLong() else 0L
        }
        samples?.record(duration, budget)
    }

    init {
        decor.addOnAttachStateChangeListener(this)
        if (decor.isAttachedToWindow) onViewAttachedToWindow(decor)
    }

    override fun onViewAttachedToWindow(view: View) {
        refreshHz = view.display?.refreshRate ?: 0f
        view.overlay.add(badge)
        view.addOnLayoutChangeListener(badge)
        if (handler != null && view.isHardwareAccelerated) {
            window.addOnFrameMetricsAvailableListener(listener, handler)
            observing = true
        }
    }

    override fun onViewDetachedFromWindow(view: View) {
        if (observing) {
            window.removeOnFrameMetricsAvailableListener(listener)
            observing = false
        }
        view.removeOnLayoutChangeListener(badge)
        view.overlay.remove(badge)
    }

    fun publish(fps: Int) {
        refreshHz = decor.display?.refreshRate ?: 0f
        badge.publish(fps, refreshHz, handler != null, samples?.take())
    }

    fun close() {
        decor.removeOnAttachStateChangeListener(this)
        if (decor.isAttachedToWindow) onViewDetachedFromWindow(decor)
    }
}

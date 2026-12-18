package com.ai.assistance.operit.ui.common.displays

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.ai.assistance.operit.ui.theme.script.text.ThemeText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import com.ai.assistance.operit.R
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ai.assistance.operit.services.ServiceLifecycleOwner
import com.ai.assistance.operit.util.logging.AppLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * PhoneAgent UI 自动化进度悬浮卡片。
 * 在屏幕底部显示简短任务阶段与暂停、停止按钮；步骤计数只保留在内部状态中。
 */
class UIAutomationProgressOverlay private constructor(private val context: Context) {
    private val TAG = "UIAutomationProgressOverlay"

    companion object {
        @Volatile
        private var instance: UIAutomationProgressOverlay? = null

        fun getInstance(context: Context): UIAutomationProgressOverlay {
            return instance ?: synchronized(this) {
                instance ?: UIAutomationProgressOverlay(context.applicationContext).also { instance = it }
            }
        }
    }

    private var windowManager: WindowManager? = null
    private var overlayView: ComposeView? = null
    private var borderView: ComposeView? = null
    private var lifecycleOwner: ServiceLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var borderLayoutParams: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())

    data class ProgressInfo(
        val currentStep: Int,
        val totalSteps: Int,
        val status: PhoneAgentUiStatus
    )

    private var progressInfo by mutableStateOf<ProgressInfo?>(null)
    private var isPaused by mutableStateOf(false)
    private var enterRequest by mutableStateOf<CompletableDeferred<Boolean>?>(null)

    // 一个回车请求对应一个按钮实例。关闭卡片或超时都不能把确认延续到下个动作。
    internal suspend fun confirmEnter(): Boolean = withContext(Dispatchers.Main.immediate) {
        if (overlayView?.isAttachedToWindow != true || isPaused || enterRequest != null) return@withContext false
        val request = CompletableDeferred<Boolean>()
        enterRequest = request
        try {
            withTimeoutOrNull(60_000L) { request.await() } == true
        } finally {
            if (enterRequest === request) enterRequest = null
            request.cancel()
        }
    }

    internal var voiceGuide by mutableStateOf<((String) -> Unit)?>(null)
    private var cancelCallback: (() -> Unit)? = null
    private var takeOverToggleCallback: ((Boolean) -> Unit)? = null
    private var borderEnabled = false

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            handler.post {
                try {
                    action()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error executing on main thread", e)
                }
            }
        }
    }

    private fun ensureOverlay() {
        try {
            ensureOverlayInfrastructure()

            if (overlayView == null) {
                val params = WindowManager.LayoutParams().apply {
                    width = WindowManager.LayoutParams.MATCH_PARENT
                    height = WindowManager.LayoutParams.WRAP_CONTENT
                    type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    } else {
                        @Suppress("DEPRECATION")
                        WindowManager.LayoutParams.TYPE_PHONE
                    }
                    // 不获取输入焦点，但允许点击卡片区域
                    flags = WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    format = PixelFormat.TRANSLUCENT
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    y = (16 * context.resources.displayMetrics.density).toInt()
                }

                layoutParams = params

                overlayView = ComposeView(context).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                    setViewTreeLifecycleOwner(lifecycleOwner)
                    setViewTreeViewModelStoreOwner(lifecycleOwner)
                    setViewTreeSavedStateRegistryOwner(lifecycleOwner)

                    setContent {
                        val info = progressInfo
                        val paused = isPaused
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (info != null) {
                                ProgressCard(
                                    info = info,
                                    isPaused = paused,
                                    enterRequest = enterRequest,
                                    voiceGuide = voiceGuide,
                                    onCancel = {
                                        if (overlayView === this@apply) {
                                            val cancel = cancelCallback
                                            cancelCallback = null
                                            cancel?.invoke()
                                        }
                                    },
                                    onToggleTakeOver = { newPaused ->
                                        if (overlayView === this@apply) {
                                            isPaused = newPaused
                                            takeOverToggleCallback?.invoke(newPaused)
                                        }
                                    },
                                    onDragBy = { dy -> moveOverlayBy(dy) }
                                )
                            }
                        }
                    }
                }

                windowManager?.addView(overlayView, params)
            }

            if (borderEnabled) {
                ensureBorderOverlay()
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error creating UIAutomationProgressOverlay", e)
            // 卡片可能已挂载而边框添加失败，不能只清空引用留下无法关闭的窗口。
            hide()
        }
    }

    private fun ensureOverlayInfrastructure() {
        if (windowManager == null) {
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        }
        if (lifecycleOwner == null) {
            lifecycleOwner = ServiceLifecycleOwner().apply {
                handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
                handleLifecycleEvent(Lifecycle.Event.ON_START)
                handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            }
        }
    }

    private fun ensureBorderOverlay() {
        if (borderView != null) return

        val wm = windowManager ?: return
        ensureOverlayInfrastructure()

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.FLAG_FULLSCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = automationPassthroughAlpha(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        borderLayoutParams = params
        borderView = ComposeView(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setContent {
                FullscreenRainbowBorder()
            }
            visibility = if (progressInfo != null) View.VISIBLE else View.GONE
            alpha = if (progressInfo != null) 1f else 0f
        }

        wm.addView(borderView, params)
    }

    fun setBorderEnabled(enabled: Boolean) {
        runOnMainThread {
            borderEnabled = enabled
            if (enabled) {
                try {
                    ensureOverlay()
                    borderView?.visibility = if (progressInfo != null) View.VISIBLE else View.GONE
                    borderView?.alpha = if (progressInfo != null) 1f else 0f
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error enabling rainbow border overlay", e)
                }
            } else {
                borderView?.let { view ->
                    try {
                        windowManager?.removeView(view)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error removing rainbow border overlay", e)
                    }
                }
                borderView = null
                borderLayoutParams = null
            }
        }
    }

    fun show(
        totalSteps: Int,
        initialStatus: PhoneAgentUiStatus,
        onCancel: () -> Unit,
        onToggleTakeOver: (Boolean) -> Unit
    ) {
        runOnMainThread {
            ensureOverlay()
            cancelCallback = onCancel
            takeOverToggleCallback = onToggleTakeOver
            isPaused = false
            progressInfo = ProgressInfo(currentStep = 1, totalSteps = totalSteps, status = initialStatus)
            if (borderEnabled) {
                borderView?.visibility = View.VISIBLE
                borderView?.alpha = 1f
            }
            overlayView?.visibility = View.VISIBLE
            overlayView?.alpha = 1f
        }
    }

    fun updateProgress(currentStep: Int, totalSteps: Int, status: PhoneAgentUiStatus) {
        runOnMainThread {
            if (overlayView == null) return@runOnMainThread
            val safeCurrent = if (currentStep <= 0) 1 else currentStep
            progressInfo = ProgressInfo(currentStep = safeCurrent, totalSteps = totalSteps, status = status)
        }
    }

    fun hide() {
        runOnMainThread {
            val wm = windowManager
            val card = overlayView
            val border = borderView
            val owner = lifecycleOwner
            // 先断开旧窗口的回调。即使生命周期观察者抛错，也要分别移除卡片和边框。
            enterRequest?.complete(false)
            enterRequest = null
            progressInfo = null
            cancelCallback = null
            takeOverToggleCallback = null
            isPaused = false
            overlayView = null
            borderView = null
            lifecycleOwner = null
            windowManager = null
            layoutParams = null
            borderLayoutParams = null
            try {
                owner?.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error destroying automation lifecycle", e)
            }
            for (view in listOfNotNull(card, border)) {
                try {
                    view.visibility = View.GONE
                    wm?.removeView(view)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error removing automation window", e)
                }
            }
        }
    }

    /** 只屏蔽本进度卡片，不让自身的进度文字触发画面失效。 */
    internal fun sampleExclusion(): IntArray? {
        val view = overlayView ?: return null
        if (!view.isAttachedToWindow || !view.isLaidOut) return null
        val xy = IntArray(2)
        view.getLocationOnScreen(xy)
        return intArrayOf(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }

    /** 在主线程按窗口实际范围判断；拖动或布局尚未稳定时仍须完成穿透遍历。 */
    internal fun interceptsTap(x: Int, y: Int): Boolean {
        val view = overlayView ?: return false
        if (!view.isAttachedToWindow || !view.isLaidOut || view.isLayoutRequested) return true
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return x in location[0] until location[0] + view.width && y in location[1] until location[1] + view.height
    }

    /** Keep the current phase visible while allowing an injected gesture through the card. */
    suspend fun setInputPassthrough(enabled: Boolean): Unit = withContext(Dispatchers.Main.immediate) {
        val view = overlayView ?: return@withContext
        val params = layoutParams ?: return@withContext
        if (!enabled && params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0) return@withContext
        params.flags = if (enabled) params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        params.alpha = if (enabled) automationPassthroughAlpha(context) else 1f
        try {
            windowManager?.updateViewLayout(view, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error updating progress input passthrough", e)
            throw e
        }
        if (enabled) {
            // updateViewLayout schedules a traversal. Resume after that frame's work so DOWN
            // cannot target the old touchable card while its window update is still pending.
            suspendCancellableCoroutine<Unit> { continuation ->
                val resumeAfterTraversal = Runnable { if (continuation.isActive) continuation.resume(Unit) }
                val nextFrame = Runnable { handler.post(resumeAfterTraversal) }
                view.postOnAnimation(nextFrame)
                continuation.invokeOnCancellation {
                    view.removeCallbacks(nextFrame)
                    handler.removeCallbacks(resumeAfterTraversal)
                }
            }
        }
    }

    /** Screenshot capture hides the card; the border represents the entire active tool call. */
    suspend fun setOverlayVisible(visible: Boolean) {
        try {
            withContext(Dispatchers.Main) {
                val view = overlayView ?: return@withContext
                val wm = windowManager ?: return@withContext
                val params = (view.layoutParams as? WindowManager.LayoutParams) ?: layoutParams ?: return@withContext

                val shouldHide = !visible || progressInfo == null

                if (shouldHide) {
                    params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                }

                view.alpha = if (shouldHide) 0f else 1f
                view.visibility = if (shouldHide) View.GONE else View.VISIBLE

                try {
                    wm.updateViewLayout(view, params)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error updating overlay layout", e)
                }

                layoutParams = params
                borderView?.let { border ->
                    val active = borderEnabled && progressInfo != null
                    border.alpha = if (active) 1f else 0f
                    border.visibility = if (active) View.VISIBLE else View.GONE
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error setting overlay visibility", e)
        }
    }

    private fun moveOverlayBy(dy: Float) {
        runOnMainThread {
            val wm = windowManager ?: return@runOnMainThread
            val view = overlayView ?: return@runOnMainThread
            val params = (view.layoutParams as? WindowManager.LayoutParams) ?: layoutParams ?: return@runOnMainThread

            val displayMetrics = context.resources.displayMetrics
            val screenHeight = displayMetrics.heightPixels
            val viewHeight = if (view.height > 0) view.height else params.height
            if (viewHeight <= 0) return@runOnMainThread

            val statusBarHeight = getStatusBarHeight()
            val bottomMarginPx = (16 * displayMetrics.density).toInt()

            val currentTop = screenHeight - params.y - viewHeight
            var newTop = currentTop + dy.toInt()
            val minTop = statusBarHeight
            val maxTop = (screenHeight - viewHeight - bottomMarginPx).coerceAtLeast(minTop)
            newTop = newTop.coerceIn(minTop, maxTop)

            params.y = screenHeight - newTop - viewHeight

            try {
                wm.updateViewLayout(view, params)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error moving progress overlay", e)
            }

            layoutParams = params
        }
    }

    private fun getStatusBarHeight(): Int {
        val resourceId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resourceId > 0) context.resources.getDimensionPixelSize(resourceId) else 0
    }
}

@Composable
private fun FullscreenRainbowBorder() {
    RainbowBorderOverlay()
}

@Composable
private fun ProgressCard(
    info: UIAutomationProgressOverlay.ProgressInfo,
    voiceGuide: ((String) -> Unit)?,
    isPaused: Boolean,
    enterRequest: CompletableDeferred<Boolean>?,
    onCancel: () -> Unit,
    onToggleTakeOver: (Boolean) -> Unit,
    onDragBy: (Float) -> Unit
) {
    val visibleStatus = if (isPaused) PhoneAgentUiStatus.Paused else info.status
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onDragBy(dragAmount.y)
                    }
                )
            }
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = visibleStatus.icon,
                        contentDescription = null,
                        tint = if (visibleStatus.needsAttention)
                            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.phone_agent_title),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(if (enterRequest != null) R.string.phone_agent_enter_warning else visibleStatus.labelResId),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                            maxLines = if (enterRequest != null) 3 else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isPaused && voiceGuide != null) PhoneVoiceGuide(voiceGuide) { onToggleTakeOver(false) }
                    if (enterRequest != null) {
                        TextButton(onClick = { enterRequest.complete(true) }) {
                            Text(text = stringResource(R.string.phone_agent_allow_enter))
                        }
                    }
                    IconButton(onClick = { onToggleTakeOver(!isPaused) }) {
                        Icon(
                            imageVector = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            contentDescription = if (isPaused) stringResource(R.string.phone_agent_resume_task) else stringResource(R.string.phone_agent_pause_task),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.phone_agent_stop_task),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
